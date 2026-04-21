package com.agency.mtacontrol.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Per-user secret store. Kept separate from the org-level {@link Vault} so each
 * user's private SSH keys, API tokens, and personal credentials never leak to
 * other team members through the shared credential UI.
 *
 * <p>Persisted at {@code <vaultDir>/users/<username>/personal-vault.enc},
 * encrypted with the same master password as the main vault — isolation is at
 * the file and UI layer, not cryptographic.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class PersonalVault {

    private int version = 1;
    private String username;
    private long revision = 0;
    private Instant createdAt = Instant.now();
    private Instant lastModifiedAt = Instant.now();

    private List<PersonalSecret> secrets = new ArrayList<>();

    public int getVersion() { return version; }
    public void setVersion(int version) { this.version = version; }

    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }

    public long getRevision() { return revision; }
    public void setRevision(long revision) { this.revision = revision; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public Instant getLastModifiedAt() { return lastModifiedAt; }
    public void setLastModifiedAt(Instant lastModifiedAt) { this.lastModifiedAt = lastModifiedAt; }

    public List<PersonalSecret> getSecrets() {
        if (secrets == null) secrets = new ArrayList<>();
        return secrets;
    }
    public void setSecrets(List<PersonalSecret> secrets) { this.secrets = secrets; }

    public void markModified() {
        this.lastModifiedAt = Instant.now();
        this.revision++;
    }

    public enum SecretType { SSH_KEY, API_TOKEN, PASSWORD, NOTE, OTHER }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class PersonalSecret {
        private String id = UUID.randomUUID().toString();
        private String name;
        private SecretType type = SecretType.OTHER;
        /** Optional — e.g. the account name an API token belongs to. */
        private String accountName;
        /** The actual secret value (private key, token, password). */
        private String value;
        private String notes;
        private Instant createdAt = Instant.now();
        private Instant lastModifiedAt = Instant.now();

        public String getId() { return id; }
        public void setId(String id) { this.id = id; }

        public String getName() { return name; }
        public void setName(String name) { this.name = name; }

        public SecretType getType() { return type; }
        public void setType(SecretType type) { this.type = type; }

        public String getAccountName() { return accountName; }
        public void setAccountName(String accountName) { this.accountName = accountName; }

        public String getValue() { return value; }
        public void setValue(String value) { this.value = value; }

        public String getNotes() { return notes; }
        public void setNotes(String notes) { this.notes = notes; }

        public Instant getCreatedAt() { return createdAt; }
        public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

        public Instant getLastModifiedAt() { return lastModifiedAt; }
        public void setLastModifiedAt(Instant lastModifiedAt) { this.lastModifiedAt = lastModifiedAt; }
    }
}
