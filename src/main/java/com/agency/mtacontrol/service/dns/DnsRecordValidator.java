package com.agency.mtacontrol.service.dns;

import java.util.regex.Pattern;

/**
 * Validates DNS record content by type.
 * Returns null on success, error message string on failure.
 */
public final class DnsRecordValidator {

    private static final Pattern IPV4 = Pattern.compile(
            "^((25[0-5]|2[0-4]\\d|[01]?\\d\\d?)\\.){3}(25[0-5]|2[0-4]\\d|[01]?\\d\\d?)$");

    private static final Pattern IPV6 = Pattern.compile(
            "^([0-9a-fA-F]{0,4}:){2,7}[0-9a-fA-F]{0,4}$|" +
            "^::([0-9a-fA-F]{1,4}:){0,5}[0-9a-fA-F]{0,4}$|" +
            "^([0-9a-fA-F]{1,4}:){1,6}:[0-9a-fA-F]{0,4}$|" +
            "^([0-9a-fA-F]{1,4}:){7}[0-9a-fA-F]{1,4}$");

    private static final Pattern HOSTNAME = Pattern.compile(
            "^([a-zA-Z0-9_]([a-zA-Z0-9_-]*[a-zA-Z0-9])?\\.)*[a-zA-Z0-9]([a-zA-Z0-9-]*[a-zA-Z0-9])?\\.?$");

    private DnsRecordValidator() {}

    /**
     * Validate a DNS record. Returns null if valid, error message if invalid.
     */
    public static String validate(UnifiedDnsRecord record) {
        if (record == null) return "Record is null";
        if (record.getType() == null) return "Record type is required";
        if (record.getHostname() == null || record.getHostname().isBlank()) return "Hostname is required";
        if (record.getValues() == null || record.getValues().isEmpty()) return "Value is required";
        if (record.getTtl() < 0) return "TTL must be a positive number";

        String value = record.getPrimaryValue();
        if (value == null || value.isBlank()) return "Value cannot be empty";

        return switch (record.getType()) {
            case A -> validateA(value);
            case AAAA -> validateAAAA(value);
            case TXT -> validateTxt(value);
            case MX -> validateMx(record);
            case CNAME -> validateCname(record);
            case NS -> validateHostnameValue(value, "NS");
            case SRV -> validateSrv(record);
            case CAA -> validateCaa(value);
            case PTR -> validateHostnameValue(value, "PTR");
            case SOA -> "SOA records cannot be created or modified directly";
        };
    }

    private static String validateA(String value) {
        if (!IPV4.matcher(value.trim()).matches()) {
            return "Invalid IPv4 address. Expected format: 192.168.1.1";
        }
        return null;
    }

    private static String validateAAAA(String value) {
        if (!IPV6.matcher(value.trim()).matches()) {
            return "Invalid IPv6 address. Expected format: 2001:db8::1";
        }
        return null;
    }

    private static String validateTxt(String value) {
        if (value.isBlank()) return "TXT record value cannot be empty";
        return null;
    }

    private static String validateMx(UnifiedDnsRecord record) {
        if (record.getPriority() == null) return "MX priority is required";
        if (record.getPriority() < 0 || record.getPriority() > 65535) {
            return "MX priority must be between 0 and 65535";
        }
        String value = record.getPrimaryValue();
        if (!HOSTNAME.matcher(value.trim()).matches()) {
            return "MX value must be a valid hostname (e.g., mail.example.com.)";
        }
        return null;
    }

    private static String validateCname(UnifiedDnsRecord record) {
        String hostname = record.getHostname();
        if ("@".equals(hostname) || hostname.isBlank()) {
            return "CNAME record cannot be at the zone apex (@)";
        }
        String value = record.getPrimaryValue();
        if (!HOSTNAME.matcher(value.trim()).matches()) {
            return "CNAME value must be a valid hostname (e.g., www.example.com.)";
        }
        return null;
    }

    private static String validateSrv(UnifiedDnsRecord record) {
        if (record.getPriority() == null) return "SRV priority is required";
        if (record.getPriority() < 0 || record.getPriority() > 65535) {
            return "SRV priority must be between 0 and 65535";
        }
        if (record.getWeight() == null) return "SRV weight is required";
        if (record.getWeight() < 0 || record.getWeight() > 65535) {
            return "SRV weight must be between 0 and 65535";
        }
        if (record.getPort() == null) return "SRV port is required";
        if (record.getPort() < 0 || record.getPort() > 65535) {
            return "SRV port must be between 0 and 65535";
        }
        String value = record.getPrimaryValue();
        if (!HOSTNAME.matcher(value.trim()).matches()) {
            return "SRV target must be a valid hostname";
        }
        return null;
    }

    private static String validateCaa(String value) {
        String trimmed = value.trim();
        if (!trimmed.matches("^\\d+\\s+(issue|issuewild|iodef|contactemail|contactphone)\\s+.+$")) {
            return "CAA format: <flags> <tag> <value> (e.g., '0 issue letsencrypt.org')";
        }
        return null;
    }

    private static String validateHostnameValue(String value, String typeName) {
        if (!HOSTNAME.matcher(value.trim()).matches()) {
            return typeName + " value must be a valid hostname (e.g., ns1.example.com.)";
        }
        return null;
    }
}
