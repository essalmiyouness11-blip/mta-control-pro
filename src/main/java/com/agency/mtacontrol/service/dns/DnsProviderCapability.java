package com.agency.mtacontrol.service.dns;

import java.util.EnumSet;
import java.util.Set;

/**
 * Describes what a DNS provider can do beyond the base DnsProvider interface.
 * Used by DnsRecordService to determine available operations per provider.
 */
public enum DnsProviderCapability {

    LIST_ALL_RECORDS,
    CREATE_RECORD,
    UPDATE_RECORD,
    DELETE_RECORD,
    BULK_OPERATIONS,

    RECORD_TYPE_A,
    RECORD_TYPE_AAAA,
    RECORD_TYPE_TXT,
    RECORD_TYPE_MX,
    RECORD_TYPE_CNAME,
    RECORD_TYPE_NS,
    RECORD_TYPE_SRV,
    RECORD_TYPE_CAA,
    RECORD_TYPE_PTR,
    RECORD_TYPE_SOA;

    public static Set<DnsProviderCapability> forCloudflare() {
        return EnumSet.of(LIST_ALL_RECORDS, CREATE_RECORD, UPDATE_RECORD, DELETE_RECORD,
                RECORD_TYPE_A, RECORD_TYPE_AAAA, RECORD_TYPE_TXT, RECORD_TYPE_MX,
                RECORD_TYPE_CNAME, RECORD_TYPE_NS, RECORD_TYPE_SRV, RECORD_TYPE_CAA);
    }

    public static Set<DnsProviderCapability> forDesec() {
        return EnumSet.of(LIST_ALL_RECORDS, CREATE_RECORD, UPDATE_RECORD, DELETE_RECORD,
                BULK_OPERATIONS, RECORD_TYPE_A, RECORD_TYPE_AAAA, RECORD_TYPE_TXT,
                RECORD_TYPE_MX, RECORD_TYPE_CNAME, RECORD_TYPE_NS, RECORD_TYPE_SRV,
                RECORD_TYPE_PTR);
    }

    public static Set<DnsProviderCapability> forGoDaddy() {
        return EnumSet.of(LIST_ALL_RECORDS, CREATE_RECORD, UPDATE_RECORD, DELETE_RECORD,
                RECORD_TYPE_A, RECORD_TYPE_AAAA, RECORD_TYPE_TXT, RECORD_TYPE_MX,
                RECORD_TYPE_CNAME, RECORD_TYPE_NS, RECORD_TYPE_SRV);
    }

    public static Set<DnsProviderCapability> forNamecheap() {
        return EnumSet.of(LIST_ALL_RECORDS, CREATE_RECORD, UPDATE_RECORD, DELETE_RECORD,
                RECORD_TYPE_A, RECORD_TYPE_AAAA, RECORD_TYPE_TXT, RECORD_TYPE_MX,
                RECORD_TYPE_CNAME);
    }

    /**
     * Get capabilities for a provider by name.
     */
    public static Set<DnsProviderCapability> forProvider(String providerName) {
        if (providerName == null) return EnumSet.noneOf(DnsProviderCapability.class);
        return switch (providerName) {
            case "Cloudflare" -> forCloudflare();
            case "DeSec" -> forDesec();
            case "GoDaddy" -> forGoDaddy();
            case "Namecheap" -> forNamecheap();
            default -> EnumSet.noneOf(DnsProviderCapability.class);
        };
    }

    /**
     * Check if a provider's capabilities include support for a given record type.
     */
    public static boolean supportsType(Set<DnsProviderCapability> capabilities, UnifiedDnsRecord.RecordType type) {
        if (capabilities == null || type == null) return false;
        DnsProviderCapability cap = typeToCapability(type);
        return cap != null && capabilities.contains(cap);
    }

    /**
     * Get the set of supported record types for a given capability set.
     */
    public static Set<UnifiedDnsRecord.RecordType> getSupportedTypes(Set<DnsProviderCapability> capabilities) {
        EnumSet<UnifiedDnsRecord.RecordType> types = EnumSet.noneOf(UnifiedDnsRecord.RecordType.class);
        for (UnifiedDnsRecord.RecordType type : UnifiedDnsRecord.RecordType.values()) {
            if (supportsType(capabilities, type)) {
                types.add(type);
            }
        }
        return types;
    }

    private static DnsProviderCapability typeToCapability(UnifiedDnsRecord.RecordType type) {
        return switch (type) {
            case A -> RECORD_TYPE_A;
            case AAAA -> RECORD_TYPE_AAAA;
            case TXT -> RECORD_TYPE_TXT;
            case MX -> RECORD_TYPE_MX;
            case CNAME -> RECORD_TYPE_CNAME;
            case NS -> RECORD_TYPE_NS;
            case SRV -> RECORD_TYPE_SRV;
            case CAA -> RECORD_TYPE_CAA;
            case PTR -> RECORD_TYPE_PTR;
            case SOA -> RECORD_TYPE_SOA;
        };
    }
}
