package com.agency.mtacontrol.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Model for IP renewal operation history/audit log.
 * Serialized to JSON for persistence.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class RenewalHistory {

    private String id;
    private Instant timestamp;
    private List<String> instanceIds = new ArrayList<>();
    private int totalIps;
    private int successCount;
    private int failedCount;
    private boolean success;
    private String message;
    private List<Entry> entries = new ArrayList<>();

    public RenewalHistory() {}

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public Instant getTimestamp() { return timestamp; }
    public void setTimestamp(Instant timestamp) { this.timestamp = timestamp; }

    public List<String> getInstanceIds() { return instanceIds; }
    public void setInstanceIds(List<String> instanceIds) { this.instanceIds = instanceIds; }

    public int getTotalIps() { return totalIps; }
    public void setTotalIps(int totalIps) { this.totalIps = totalIps; }

    public int getSuccessCount() { return successCount; }
    public void setSuccessCount(int successCount) { this.successCount = successCount; }

    public int getFailedCount() { return failedCount; }
    public void setFailedCount(int failedCount) { this.failedCount = failedCount; }

    public boolean isSuccess() { return success; }
    public void setSuccess(boolean success) { this.success = success; }

    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }

    public List<Entry> getEntries() { return entries; }
    public void setEntries(List<Entry> entries) { this.entries = entries; }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Entry {
        private String instanceName;
        private String instanceId;
        private String privateIp;
        private String oldPublicIp;
        private String newPublicIp;
        private String rdns;
        private boolean success;
        private String error;

        public Entry() {}

        public String getInstanceName() { return instanceName; }
        public void setInstanceName(String instanceName) { this.instanceName = instanceName; }

        public String getInstanceId() { return instanceId; }
        public void setInstanceId(String instanceId) { this.instanceId = instanceId; }

        public String getPrivateIp() { return privateIp; }
        public void setPrivateIp(String privateIp) { this.privateIp = privateIp; }

        public String getOldPublicIp() { return oldPublicIp; }
        public void setOldPublicIp(String oldPublicIp) { this.oldPublicIp = oldPublicIp; }

        public String getNewPublicIp() { return newPublicIp; }
        public void setNewPublicIp(String newPublicIp) { this.newPublicIp = newPublicIp; }

        public String getRdns() { return rdns; }
        public void setRdns(String rdns) { this.rdns = rdns; }

        public boolean isSuccess() { return success; }
        public void setSuccess(boolean success) { this.success = success; }

        public String getError() { return error; }
        public void setError(String error) { this.error = error; }
    }
}
