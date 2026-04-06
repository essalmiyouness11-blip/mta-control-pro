package com.agency.mtacontrol.service.ssh;

import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.model.SshCredentialProfile;
import com.agency.mtacontrol.model.Vault;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * Centralized SSH credential resolution with hierarchical fallback.
 * Resolution order:
 *   1. Per-server by serverId
 *   2. Custom profile assignment (manually assigned profiles)
 *   3. Server label → serverLabels map → instanceId → credentials
 *   4. Host/IP match across all SSH credentials
 *   5. Provider-scoped profiles (profiles with scope=PROVIDER matching server's provider)
 *   6. Provider-level default (legacy single provider default)
 *   7. Global-scoped profiles (profiles with scope=GLOBAL)
 *   8. Global SSH default (legacy single global default)
 */
public final class SshCredentialResolver {

    private static final Logger log = LoggerFactory.getLogger(SshCredentialResolver.class);

    private SshCredentialResolver() {}

    public enum ResolutionSource {
        SERVER_ID("Per-server"),
        PROFILE("Custom Profile"),
        LABEL_MAP("Label mapping"),
        HOST_IP("Host/IP match"),
        PROVIDER_PROFILE("Provider Profile"),
        PROVIDER_DEFAULT("Provider default"),
        GLOBAL_PROFILE("Global Profile"),
        GLOBAL_DEFAULT("Global default");

        private final String displayName;

        ResolutionSource(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }
    }

    public static class ResolvedCredentials {
        private final Credentials.SshCredentials credentials;
        private final ResolutionSource source;

        public ResolvedCredentials(Credentials.SshCredentials credentials, ResolutionSource source) {
            this.credentials = credentials;
            this.source = source;
        }

        public Credentials.SshCredentials getCredentials() {
            return credentials;
        }

        public ResolutionSource getSource() {
            return source;
        }
    }

    /**
     * Resolve SSH credentials for the given server using 5-step hierarchy.
     * Returns null if no credentials found at any level.
     */
    public static ResolvedCredentials resolve(Vault vault, Server server) {
        if (vault == null || server == null) return null;

        String serverHost = resolveHost(server);

        // Step 1: Direct serverId lookup
        if (server.getId() != null) {
            Credentials.SshCredentials cred = vault.findSshCredentials(server.getId());
            if (cred != null) {
                ensureHost(cred, serverHost);
                return new ResolvedCredentials(cred, ResolutionSource.SERVER_ID);
            }
        }

        // Step 1.5: Profile assignment — check if server has a named profile assigned
        if (server.getId() != null) {
            String profileId = vault.getAssignedProfileId(server.getId());
            if (profileId != null) {
                SshCredentialProfile profile = vault.findSshProfile(profileId);
                if (profile != null && profile.isConfigured()) {
                    log.debug("Resolved SSH via profile '{}' for server {} (by ID)", profile.getName(), server.getDisplayName());
                    Credentials.SshCredentials cred = profile.toCredentials(serverHost);
                    return new ResolvedCredentials(cred, ResolutionSource.PROFILE);
                }
            }
        }
        // Also check by display name for profile assignment
        if (server.getDisplayName() != null) {
            String profileId = vault.getAssignedProfileId(server.getDisplayName());
            if (profileId != null) {
                SshCredentialProfile profile = vault.findSshProfile(profileId);
                if (profile != null && profile.isConfigured()) {
                    log.debug("Resolved SSH via profile '{}' for server {} (by name)", profile.getName(), server.getDisplayName());
                    Credentials.SshCredentials cred = profile.toCredentials(serverHost);
                    return new ResolvedCredentials(cred, ResolutionSource.PROFILE);
                }
            }
        }

        // Step 2: Label → serverLabels map → credentials
        if (server.getLabel() != null) {
            String instanceId = vault.getServerLabels().get(server.getLabel());
            if (instanceId != null) {
                Credentials.SshCredentials cred = vault.findSshCredentials(instanceId);
                if (cred != null) {
                    ensureHost(cred, serverHost);
                    return new ResolvedCredentials(cred, ResolutionSource.LABEL_MAP);
                }
            }
        }

        // Step 3: Match by host/IP across all SSH credentials
        if (serverHost != null) {
            for (Credentials cred : vault.getCredentials()) {
                if (cred instanceof Credentials.SshCredentials sshCred) {
                    if (serverHost.equals(sshCred.getHost())) {
                        return new ResolvedCredentials(sshCred, ResolutionSource.HOST_IP);
                    }
                }
            }
        }

        // Step 4: Provider-scoped profiles (multiple profiles, ordered by priority)
        if (server.getProvider() != null) {
            List<SshCredentialProfile> providerProfiles = vault.getProviderProfiles(server.getProvider());
            for (SshCredentialProfile pp : providerProfiles) {
                if (pp.isConfigured()) {
                    log.debug("Resolved SSH via provider profile '{}' for server {} (provider={})",
                            pp.getName(), server.getDisplayName(), server.getProvider());
                    Credentials.SshCredentials cred = pp.toCredentials(serverHost);
                    return new ResolvedCredentials(cred, ResolutionSource.PROVIDER_PROFILE);
                }
            }
        }

        // Step 5: Legacy provider-level default
        if (server.getProvider() != null) {
            Credentials.SshCredentials providerDefault = vault.getProviderSshDefault(server.getProvider());
            if (providerDefault != null && hasAuth(providerDefault)) {
                Credentials.SshCredentials merged = mergeTemplate(providerDefault, server);
                return new ResolvedCredentials(merged, ResolutionSource.PROVIDER_DEFAULT);
            }
        }

        // Step 6: Global-scoped profiles (multiple profiles, ordered by priority)
        List<SshCredentialProfile> globalProfiles = vault.getGlobalProfiles();
        for (SshCredentialProfile gp : globalProfiles) {
            if (gp.isConfigured()) {
                log.debug("Resolved SSH via global profile '{}' for server {}",
                        gp.getName(), server.getDisplayName());
                Credentials.SshCredentials cred = gp.toCredentials(serverHost);
                return new ResolvedCredentials(cred, ResolutionSource.GLOBAL_PROFILE);
            }
        }

        // Step 7: Legacy global default
        Credentials.SshCredentials globalDefault = vault.getGlobalSshCredentials();
        if (globalDefault != null && hasAuth(globalDefault)) {
            Credentials.SshCredentials merged = mergeTemplate(globalDefault, server);
            return new ResolvedCredentials(merged, ResolutionSource.GLOBAL_DEFAULT);
        }

        return null;
    }

    /**
     * Convenience: resolve and return just the credentials (null if not found).
     */
    public static Credentials.SshCredentials resolveCredentials(Vault vault, Server server) {
        ResolvedCredentials r = resolve(vault, server);
        return r != null ? r.getCredentials() : null;
    }

    /**
     * Resolve the effective SSH host for a server.
     */
    public static String resolveHost(Server server) {
        if (server.getSshHost() != null && !server.getSshHost().isBlank()) {
            return server.getSshHost();
        }
        return server.getPrimaryPublicIp();
    }

    /**
     * Check if credentials have usable authentication configured.
     */
    private static boolean hasAuth(Credentials.SshCredentials cred) {
        if (cred.getUsername() == null || cred.getUsername().isBlank()) return false;
        if ("key".equals(cred.getAuthType())) {
            return cred.getPrivateKey() != null && !cred.getPrivateKey().isBlank();
        }
        if ("password".equals(cred.getAuthType())) {
            return cred.getPassword() != null && !cred.getPassword().isBlank();
        }
        return false;
    }

    /**
     * Ensure the credential has a host set (for per-server creds that may be missing it).
     */
    private static void ensureHost(Credentials.SshCredentials cred, String serverHost) {
        if ((cred.getHost() == null || cred.getHost().isBlank()) && serverHost != null) {
            cred.setHost(serverHost);
        }
    }

    /**
     * Create a copy of a template credential merged with server-specific host/port.
     * Templates (global/provider defaults) have no host — we fill it from the server.
     */
    private static Credentials.SshCredentials mergeTemplate(Credentials.SshCredentials template, Server server) {
        Credentials.SshCredentials merged = new Credentials.SshCredentials();
        merged.setHost(resolveHost(server));
        merged.setPort(template.getPort() > 0 ? template.getPort() : 22);
        merged.setUsername(template.getUsername());
        merged.setAuthType(template.getAuthType());
        merged.setPassword(template.getPassword());
        merged.setPrivateKey(template.getPrivateKey());
        merged.setPassphrase(template.getPassphrase());
        merged.setServerId(server.getId());
        merged.setLabel(template.getLabel());
        return merged;
    }
}
