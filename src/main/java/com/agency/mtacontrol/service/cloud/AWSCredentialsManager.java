package com.agency.mtacontrol.service.cloud;

import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.security.SecureMemory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.auth.credentials.*;
import software.amazon.awssdk.profiles.ProfileFile;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.ec2.Ec2Client;
import software.amazon.awssdk.services.sts.StsClient;
import software.amazon.awssdk.services.sts.model.GetCallerIdentityResponse;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Secure AWS Credentials Manager supporting multiple authentication methods.
 *
 * Priority order (most secure first):
 * 1. AWS Profile (~/.aws/credentials) - RECOMMENDED
 * 2. IAM Instance Role (when running on EC2)
 * 3. Environment Variables
 * 4. Explicit credentials (encrypted in vault)
 */
public class AWSCredentialsManager {

    private static final Logger log = LoggerFactory.getLogger(AWSCredentialsManager.class);

    public enum AuthMethod {
        AWS_PROFILE("AWS Profile (Recommended)", "Uses ~/.aws/credentials file - most secure"),
        INSTANCE_ROLE("IAM Instance Role", "For EC2 instances with attached role"),
        ENVIRONMENT("Environment Variables", "Uses AWS_ACCESS_KEY_ID and AWS_SECRET_ACCESS_KEY"),
        EXPLICIT("Access Keys", "Enter keys directly (encrypted in vault)");

        private final String displayName;
        private final String description;

        AuthMethod(String displayName, String description) {
            this.displayName = displayName;
            this.description = description;
        }

        public String getDisplayName() {
            return displayName;
        }

        public String getDescription() {
            return description;
        }
    }

    private AuthMethod currentMethod = AuthMethod.AWS_PROFILE;
    private String profileName = "default";
    private Region region = Region.EU_WEST_1;
    private AwsCredentialsProvider credentialsProvider;

    // For explicit credentials (stored encrypted in vault)
    private Credentials.AwsCredentials explicitCredentials;

    public AWSCredentialsManager() {
    }

    /**
     * Returns list of available AWS profiles from ~/.aws/credentials
     */
    public List<String> getAvailableProfiles() {
        List<String> profiles = new ArrayList<>();
        try {
            Path credentialsPath = Paths.get(System.getProperty("user.home"), ".aws", "credentials");
            if (credentialsPath.toFile().exists()) {
                ProfileFile profileFile = ProfileFile.builder()
                        .content(credentialsPath)
                        .type(ProfileFile.Type.CREDENTIALS)
                        .build();
                profiles.addAll(profileFile.profiles().keySet());
            }
        } catch (Exception e) {
            log.warn("Could not read AWS profiles: {}", e.getMessage());
        }

        if (profiles.isEmpty()) {
            profiles.add("default");
        }
        return profiles;
    }

    /**
     * Configures the credentials provider based on selected method.
     */
    public void configure(AuthMethod method, String profileName, Region region) {
        this.currentMethod = method;
        this.profileName = profileName;
        this.region = region;

        this.credentialsProvider = switch (method) {
            case AWS_PROFILE -> ProfileCredentialsProvider.builder()
                    .profileName(profileName)
                    .build();
            case INSTANCE_ROLE -> InstanceProfileCredentialsProvider.builder()
                    .build();
            case ENVIRONMENT -> EnvironmentVariableCredentialsProvider.create();
            case EXPLICIT -> {
                if (explicitCredentials == null) {
                    throw new IllegalStateException("Explicit credentials not set");
                }
                yield StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(
                                explicitCredentials.getAccessKeyId(),
                                explicitCredentials.getSecretAccessKey()
                        )
                );
            }
        };

        log.info("AWS credentials configured: method={}, profile={}, region={}",
                method, profileName, region);
    }

    /**
     * Sets explicit credentials (will be encrypted in vault).
     */
    public void setExplicitCredentials(String accessKeyId, char[] secretAccessKey) {
        this.explicitCredentials = new Credentials.AwsCredentials();
        this.explicitCredentials.setAccessKeyId(accessKeyId);
        this.explicitCredentials.setSecretAccessKey(new String(secretAccessKey));
        this.explicitCredentials.setRegion(region.id());

        // Wipe the input
        SecureMemory.wipe(secretAccessKey);
    }

    /**
     * Sets explicit credentials from vault.
     */
    public void setExplicitCredentials(Credentials.AwsCredentials credentials) {
        this.explicitCredentials = credentials;
        if (credentials.getRegion() != null) {
            this.region = Region.of(credentials.getRegion());
        }
    }

    /**
     * Tests the connection and returns account info.
     */
    public ConnectionTestResult testConnection() {
        ConnectionTestResult result = new ConnectionTestResult();

        if (credentialsProvider == null) {
            result.setSuccess(false);
            result.setErrorMessage("Credentials not configured");
            return result;
        }

        try (StsClient stsClient = StsClient.builder()
                .region(region)
                .credentialsProvider(credentialsProvider)
                .build()) {

            GetCallerIdentityResponse identity = stsClient.getCallerIdentity();

            result.setSuccess(true);
            result.setAccountId(identity.account());
            result.setArn(identity.arn());
            result.setUserId(identity.userId());

            log.info("AWS connection test successful: account={}, arn={}",
                    identity.account(), identity.arn());

        } catch (Exception e) {
            result.setSuccess(false);
            result.setErrorMessage(e.getMessage());
            log.error("AWS connection test failed", e);
        }

        return result;
    }

    /**
     * Tests EC2 access specifically.
     */
    public ConnectionTestResult testEc2Access() {
        ConnectionTestResult result = testConnection();

        if (!result.isSuccess()) {
            return result;
        }

        try (Ec2Client ec2Client = createEc2Client()) {
            // Try to describe instances (limited to 1)
            var response = ec2Client.describeInstances(r -> r.maxResults(5));
            int instanceCount = response.reservations().stream()
                    .mapToInt(r -> r.instances().size())
                    .sum();

            result.setEc2AccessOk(true);
            result.setInstanceCount(instanceCount);

            log.info("EC2 access test successful: found {} instances", instanceCount);

        } catch (Exception e) {
            result.setEc2AccessOk(false);
            result.setErrorMessage("EC2 access denied: " + e.getMessage());
            log.error("EC2 access test failed", e);
        }

        return result;
    }

    /**
     * Creates an EC2 client with current configuration.
     */
    public Ec2Client createEc2Client() {
        if (credentialsProvider == null) {
            throw new IllegalStateException("Credentials not configured");
        }

        return Ec2Client.builder()
                .region(region)
                .credentialsProvider(credentialsProvider)
                .build();
    }

    /**
     * Creates an EC2 client for a specific region.
     */
    public Ec2Client createEc2Client(Region targetRegion) {
        if (credentialsProvider == null) {
            throw new IllegalStateException("Credentials not configured");
        }

        return Ec2Client.builder()
                .region(targetRegion)
                .credentialsProvider(credentialsProvider)
                .build();
    }

    /**
     * Creates an STS client.
     */
    public StsClient createStsClient() {
        if (credentialsProvider == null) {
            throw new IllegalStateException("Credentials not configured");
        }

        return StsClient.builder()
                .region(region)
                .credentialsProvider(credentialsProvider)
                .build();
    }

    // Getters

    public AuthMethod getCurrentMethod() {
        return currentMethod;
    }

    public String getProfileName() {
        return profileName;
    }

    public Region getRegion() {
        return region;
    }

    public boolean isConfigured() {
        return credentialsProvider != null;
    }

    public Credentials.AwsCredentials getExplicitCredentials() {
        return explicitCredentials;
    }

    /**
     * Connection test result.
     */
    public static class ConnectionTestResult {
        private boolean success;
        private String accountId;
        private String arn;
        private String userId;
        private String errorMessage;
        private boolean ec2AccessOk;
        private int instanceCount;

        public boolean isSuccess() {
            return success;
        }

        public void setSuccess(boolean success) {
            this.success = success;
        }

        public String getAccountId() {
            return accountId;
        }

        public void setAccountId(String accountId) {
            this.accountId = accountId;
        }

        public String getArn() {
            return arn;
        }

        public void setArn(String arn) {
            this.arn = arn;
        }

        public String getUserId() {
            return userId;
        }

        public void setUserId(String userId) {
            this.userId = userId;
        }

        public String getErrorMessage() {
            return errorMessage;
        }

        public void setErrorMessage(String errorMessage) {
            this.errorMessage = errorMessage;
        }

        public boolean isEc2AccessOk() {
            return ec2AccessOk;
        }

        public void setEc2AccessOk(boolean ec2AccessOk) {
            this.ec2AccessOk = ec2AccessOk;
        }

        public int getInstanceCount() {
            return instanceCount;
        }

        public void setInstanceCount(int instanceCount) {
            this.instanceCount = instanceCount;
        }

        @Override
        public String toString() {
            if (success) {
                return String.format("Connected to AWS Account: %s (%s)", accountId, arn);
            } else {
                return "Connection failed: " + errorMessage;
            }
        }
    }
}
