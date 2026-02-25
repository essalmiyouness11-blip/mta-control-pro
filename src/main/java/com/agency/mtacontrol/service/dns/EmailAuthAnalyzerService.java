package com.agency.mtacontrol.service.dns;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Service for analyzing email authentication records (SPF, DKIM, DMARC).
 * Provides comprehensive validation and recommendations for email deliverability.
 */
public class EmailAuthAnalyzerService {
    private static final Logger logger = LoggerFactory.getLogger(EmailAuthAnalyzerService.class);

    private final DnsVerificationService dnsService;

    // SPF Patterns
    private static final Pattern SPF_IP4_PATTERN = Pattern.compile("ip4:([0-9./]+)");
    private static final Pattern SPF_IP6_PATTERN = Pattern.compile("ip6:([0-9a-fA-F:./]+)");
    private static final Pattern SPF_INCLUDE_PATTERN = Pattern.compile("include:([^\\s]+)");
    private static final Pattern SPF_A_PATTERN = Pattern.compile("\\ba\\b|\\ba:([^\\s]+)");
    private static final Pattern SPF_MX_PATTERN = Pattern.compile("\\bmx\\b|\\bmx:([^\\s]+)");
    private static final Pattern SPF_REDIRECT_PATTERN = Pattern.compile("redirect=([^\\s]+)");
    private static final Pattern SPF_ALL_PATTERN = Pattern.compile("([+\\-~?])all");

    // DKIM Patterns
    private static final Pattern DKIM_VERSION_PATTERN = Pattern.compile("v=DKIM1", Pattern.CASE_INSENSITIVE);
    private static final Pattern DKIM_KEY_PATTERN = Pattern.compile("p=([^;\\s]+)");
    private static final Pattern DKIM_KEY_TYPE_PATTERN = Pattern.compile("k=([^;\\s]+)");
    private static final Pattern DKIM_HASH_PATTERN = Pattern.compile("h=([^;\\s]+)");

    // DMARC Patterns
    private static final Pattern DMARC_VERSION_PATTERN = Pattern.compile("v=DMARC1", Pattern.CASE_INSENSITIVE);
    private static final Pattern DMARC_POLICY_PATTERN = Pattern.compile("p=([^;\\s]+)");
    private static final Pattern DMARC_SP_PATTERN = Pattern.compile("sp=([^;\\s]+)");
    private static final Pattern DMARC_PCT_PATTERN = Pattern.compile("pct=([0-9]+)");
    private static final Pattern DMARC_RUA_PATTERN = Pattern.compile("rua=([^;\\s]+)");
    private static final Pattern DMARC_RUF_PATTERN = Pattern.compile("ruf=([^;\\s]+)");
    private static final Pattern DMARC_ADKIM_PATTERN = Pattern.compile("adkim=([rs])");
    private static final Pattern DMARC_ASPF_PATTERN = Pattern.compile("aspf=([rs])");

    public EmailAuthAnalyzerService() {
        this.dnsService = new DnsVerificationService();
    }

    public EmailAuthAnalyzerService(DnsVerificationService dnsService) {
        this.dnsService = dnsService;
    }

    /**
     * Perform a complete email authentication analysis for a domain.
     */
    public EmailAuthReport analyzeEmailAuth(String domain) {
        return analyzeEmailAuth(domain, null);
    }

    /**
     * Perform a complete email authentication analysis with specific DKIM selectors.
     */
    public EmailAuthReport analyzeEmailAuth(String domain, List<String> dkimSelectors) {
        EmailAuthReport report = new EmailAuthReport(domain);

        // Analyze SPF
        SpfAnalysis spfAnalysis = analyzeSPF(domain);
        report.setSpfAnalysis(spfAnalysis);

        // Analyze DMARC
        DmarcAnalysis dmarcAnalysis = analyzeDMARC(domain);
        report.setDmarcAnalysis(dmarcAnalysis);

        // Analyze DKIM for each selector
        List<String> selectorsToCheck = dkimSelectors != null ? dkimSelectors : getCommonDkimSelectors();
        List<DkimAnalysis> dkimAnalyses = new ArrayList<>();

        for (String selector : selectorsToCheck) {
            DkimAnalysis dkimAnalysis = analyzeDKIM(domain, selector);
            if (dkimAnalysis.isRecordFound()) {
                dkimAnalyses.add(dkimAnalysis);
            }
        }
        report.setDkimAnalyses(dkimAnalyses);

        // Check MX records
        List<DnsVerificationService.MxRecord> mxRecords = dnsService.lookupMX(domain);
        report.setMxRecords(mxRecords);

        // Calculate overall score and generate recommendations
        report.calculateScore();
        report.generateRecommendations();

        return report;
    }

    /**
     * Analyze SPF record for a domain.
     */
    public SpfAnalysis analyzeSPF(String domain) {
        SpfAnalysis analysis = new SpfAnalysis(domain);

        String spfRecord = dnsService.lookupSPF(domain);
        analysis.setRawRecord(spfRecord);

        if (spfRecord == null || spfRecord.isEmpty()) {
            analysis.setRecordFound(false);
            analysis.addIssue(SpfIssue.NO_SPF_RECORD, "No SPF record found for domain", IssueSeverity.CRITICAL);
            return analysis;
        }

        analysis.setRecordFound(true);

        // Check if it starts with v=spf1
        if (!spfRecord.toLowerCase().startsWith("v=spf1")) {
            analysis.addIssue(SpfIssue.INVALID_VERSION, "SPF record must start with v=spf1", IssueSeverity.HIGH);
        }

        // Parse mechanisms
        parseSpfMechanisms(spfRecord, analysis);

        // Check for common issues
        validateSpfRecord(analysis);

        return analysis;
    }

    private void parseSpfMechanisms(String spfRecord, SpfAnalysis analysis) {
        // Extract IP4 addresses
        Matcher ip4Matcher = SPF_IP4_PATTERN.matcher(spfRecord);
        while (ip4Matcher.find()) {
            analysis.addIp4Mechanism(ip4Matcher.group(1));
        }

        // Extract IP6 addresses
        Matcher ip6Matcher = SPF_IP6_PATTERN.matcher(spfRecord);
        while (ip6Matcher.find()) {
            analysis.addIp6Mechanism(ip6Matcher.group(1));
        }

        // Extract includes
        Matcher includeMatcher = SPF_INCLUDE_PATTERN.matcher(spfRecord);
        while (includeMatcher.find()) {
            analysis.addInclude(includeMatcher.group(1));
        }

        // Check for 'a' mechanism
        if (SPF_A_PATTERN.matcher(spfRecord).find()) {
            analysis.setHasAMechanism(true);
        }

        // Check for 'mx' mechanism
        if (SPF_MX_PATTERN.matcher(spfRecord).find()) {
            analysis.setHasMxMechanism(true);
        }

        // Extract redirect
        Matcher redirectMatcher = SPF_REDIRECT_PATTERN.matcher(spfRecord);
        if (redirectMatcher.find()) {
            analysis.setRedirect(redirectMatcher.group(1));
        }

        // Extract policy (all mechanism)
        Matcher allMatcher = SPF_ALL_PATTERN.matcher(spfRecord);
        if (allMatcher.find()) {
            String qualifier = allMatcher.group(1);
            switch (qualifier) {
                case "-" -> analysis.setPolicy(SpfPolicy.FAIL);
                case "~" -> analysis.setPolicy(SpfPolicy.SOFTFAIL);
                case "?" -> analysis.setPolicy(SpfPolicy.NEUTRAL);
                case "+" -> analysis.setPolicy(SpfPolicy.PASS);
            }
        } else {
            analysis.setPolicy(SpfPolicy.NONE);
        }
    }

    private void validateSpfRecord(SpfAnalysis analysis) {
        String record = analysis.getRawRecord();

        // Check record length (DNS TXT limit is 255 chars per string, total ~450 recommended)
        if (record.length() > 450) {
            analysis.addIssue(SpfIssue.RECORD_TOO_LONG,
                    "SPF record is " + record.length() + " characters. Consider using fewer mechanisms.",
                    IssueSeverity.MEDIUM);
        }

        // Check DNS lookup count (max 10 allowed)
        int lookupCount = analysis.getIncludes().size();
        if (analysis.isHasAMechanism()) lookupCount++;
        if (analysis.isHasMxMechanism()) lookupCount++;
        if (analysis.getRedirect() != null) lookupCount++;

        if (lookupCount > 10) {
            analysis.addIssue(SpfIssue.TOO_MANY_LOOKUPS,
                    "SPF record causes " + lookupCount + " DNS lookups. Maximum is 10.",
                    IssueSeverity.HIGH);
        } else if (lookupCount > 7) {
            analysis.addIssue(SpfIssue.APPROACHING_LOOKUP_LIMIT,
                    "SPF record causes " + lookupCount + " DNS lookups. Approaching limit of 10.",
                    IssueSeverity.LOW);
        }

        analysis.setDnsLookupCount(lookupCount);

        // Check policy strength
        if (analysis.getPolicy() == SpfPolicy.NONE) {
            analysis.addIssue(SpfIssue.NO_ALL_MECHANISM,
                    "No 'all' mechanism found. SPF record is incomplete.",
                    IssueSeverity.HIGH);
        } else if (analysis.getPolicy() == SpfPolicy.NEUTRAL || analysis.getPolicy() == SpfPolicy.PASS) {
            analysis.addIssue(SpfIssue.WEAK_POLICY,
                    "SPF policy is too permissive. Consider using -all or ~all.",
                    IssueSeverity.MEDIUM);
        }

        // Check for deprecated ptr mechanism
        if (record.toLowerCase().contains("ptr")) {
            analysis.addIssue(SpfIssue.DEPRECATED_PTR,
                    "PTR mechanism is deprecated and slow. Consider removing it.",
                    IssueSeverity.LOW);
        }
    }

    /**
     * Analyze DKIM record for a domain and selector.
     */
    public DkimAnalysis analyzeDKIM(String domain, String selector) {
        DkimAnalysis analysis = new DkimAnalysis(domain, selector);

        String dkimRecord = dnsService.lookupDKIM(domain, selector);
        analysis.setRawRecord(dkimRecord);

        if (dkimRecord == null || dkimRecord.isEmpty()) {
            analysis.setRecordFound(false);
            return analysis;
        }

        analysis.setRecordFound(true);

        // Check version
        if (!DKIM_VERSION_PATTERN.matcher(dkimRecord).find()) {
            analysis.addIssue(DkimIssue.INVALID_VERSION, "DKIM record should contain v=DKIM1", IssueSeverity.HIGH);
        }

        // Extract public key
        Matcher keyMatcher = DKIM_KEY_PATTERN.matcher(dkimRecord);
        if (keyMatcher.find()) {
            String publicKey = keyMatcher.group(1);
            analysis.setPublicKey(publicKey);

            if (publicKey.isEmpty()) {
                analysis.addIssue(DkimIssue.KEY_REVOKED, "DKIM key is empty (revoked)", IssueSeverity.CRITICAL);
            } else {
                // Estimate key size from base64 length
                int keySize = estimateKeySize(publicKey);
                analysis.setKeySize(keySize);

                if (keySize < 1024) {
                    analysis.addIssue(DkimIssue.KEY_TOO_SHORT,
                            "DKIM key is only " + keySize + " bits. Minimum 1024 recommended.",
                            IssueSeverity.HIGH);
                } else if (keySize < 2048) {
                    analysis.addIssue(DkimIssue.KEY_SIZE_WARNING,
                            "DKIM key is " + keySize + " bits. 2048 bits recommended.",
                            IssueSeverity.LOW);
                }
            }
        } else {
            analysis.addIssue(DkimIssue.NO_PUBLIC_KEY, "No public key (p=) found in DKIM record", IssueSeverity.CRITICAL);
        }

        // Check key type
        Matcher keyTypeMatcher = DKIM_KEY_TYPE_PATTERN.matcher(dkimRecord);
        if (keyTypeMatcher.find()) {
            analysis.setKeyType(keyTypeMatcher.group(1));
        } else {
            analysis.setKeyType("rsa"); // Default
        }

        // Check hash algorithm
        Matcher hashMatcher = DKIM_HASH_PATTERN.matcher(dkimRecord);
        if (hashMatcher.find()) {
            analysis.setHashAlgorithm(hashMatcher.group(1));
        }

        return analysis;
    }

    private int estimateKeySize(String base64Key) {
        // Remove whitespace and estimate key size from base64 length
        String cleaned = base64Key.replaceAll("\\s+", "");
        // Base64 encodes 6 bits per character, RSA public key is roughly key_size * 1.5 bytes
        int bytes = (cleaned.length() * 6) / 8;
        // Rough estimate of key size
        if (bytes > 400) return 4096;
        if (bytes > 200) return 2048;
        if (bytes > 100) return 1024;
        return 512;
    }

    /**
     * Analyze DMARC record for a domain.
     */
    public DmarcAnalysis analyzeDMARC(String domain) {
        DmarcAnalysis analysis = new DmarcAnalysis(domain);

        String dmarcRecord = dnsService.lookupDMARC(domain);
        analysis.setRawRecord(dmarcRecord);

        if (dmarcRecord == null || dmarcRecord.isEmpty()) {
            analysis.setRecordFound(false);
            analysis.addIssue(DmarcIssue.NO_DMARC_RECORD, "No DMARC record found", IssueSeverity.HIGH);
            return analysis;
        }

        analysis.setRecordFound(true);

        // Check version
        if (!DMARC_VERSION_PATTERN.matcher(dmarcRecord).find()) {
            analysis.addIssue(DmarcIssue.INVALID_VERSION, "DMARC record must start with v=DMARC1", IssueSeverity.HIGH);
        }

        // Parse policy
        Matcher policyMatcher = DMARC_POLICY_PATTERN.matcher(dmarcRecord);
        if (policyMatcher.find()) {
            String policy = policyMatcher.group(1).toLowerCase();
            analysis.setPolicy(policy);

            if ("none".equals(policy)) {
                analysis.addIssue(DmarcIssue.POLICY_NONE,
                        "DMARC policy is 'none' - emails will not be rejected. Consider 'quarantine' or 'reject'.",
                        IssueSeverity.MEDIUM);
            }
        } else {
            analysis.addIssue(DmarcIssue.NO_POLICY, "No policy (p=) tag found", IssueSeverity.CRITICAL);
        }

        // Parse subdomain policy
        Matcher spMatcher = DMARC_SP_PATTERN.matcher(dmarcRecord);
        if (spMatcher.find()) {
            analysis.setSubdomainPolicy(spMatcher.group(1).toLowerCase());
        }

        // Parse percentage
        Matcher pctMatcher = DMARC_PCT_PATTERN.matcher(dmarcRecord);
        if (pctMatcher.find()) {
            int pct = Integer.parseInt(pctMatcher.group(1));
            analysis.setPercentage(pct);

            if (pct < 100) {
                analysis.addIssue(DmarcIssue.LOW_PERCENTAGE,
                        "DMARC only applies to " + pct + "% of emails. Consider increasing to 100%.",
                        IssueSeverity.LOW);
            }
        } else {
            analysis.setPercentage(100); // Default
        }

        // Parse RUA (aggregate reports)
        Matcher ruaMatcher = DMARC_RUA_PATTERN.matcher(dmarcRecord);
        if (ruaMatcher.find()) {
            analysis.setRuaEmail(ruaMatcher.group(1));
        } else {
            analysis.addIssue(DmarcIssue.NO_RUA,
                    "No aggregate report address (rua) specified. You won't receive DMARC reports.",
                    IssueSeverity.LOW);
        }

        // Parse RUF (forensic reports)
        Matcher rufMatcher = DMARC_RUF_PATTERN.matcher(dmarcRecord);
        if (rufMatcher.find()) {
            analysis.setRufEmail(rufMatcher.group(1));
        }

        // Parse alignment modes
        Matcher adkimMatcher = DMARC_ADKIM_PATTERN.matcher(dmarcRecord);
        if (adkimMatcher.find()) {
            analysis.setDkimAlignment("r".equals(adkimMatcher.group(1)) ? "relaxed" : "strict");
        } else {
            analysis.setDkimAlignment("relaxed"); // Default
        }

        Matcher aspfMatcher = DMARC_ASPF_PATTERN.matcher(dmarcRecord);
        if (aspfMatcher.find()) {
            analysis.setSpfAlignment("r".equals(aspfMatcher.group(1)) ? "relaxed" : "strict");
        } else {
            analysis.setSpfAlignment("relaxed"); // Default
        }

        return analysis;
    }

    /**
     * Get common DKIM selectors to check.
     */
    private List<String> getCommonDkimSelectors() {
        return Arrays.asList(
                "default", "selector1", "selector2", "dkim", "mail",
                "google", "k1", "s1", "s2", "email", "smtp"
        );
    }

    // ==================== Enums ====================

    public enum SpfPolicy {
        FAIL, SOFTFAIL, NEUTRAL, PASS, NONE
    }

    public enum SpfIssue {
        NO_SPF_RECORD, INVALID_VERSION, RECORD_TOO_LONG, TOO_MANY_LOOKUPS,
        APPROACHING_LOOKUP_LIMIT, NO_ALL_MECHANISM, WEAK_POLICY, DEPRECATED_PTR
    }

    public enum DkimIssue {
        INVALID_VERSION, NO_PUBLIC_KEY, KEY_REVOKED, KEY_TOO_SHORT, KEY_SIZE_WARNING
    }

    public enum DmarcIssue {
        NO_DMARC_RECORD, INVALID_VERSION, NO_POLICY, POLICY_NONE, LOW_PERCENTAGE, NO_RUA
    }

    public enum IssueSeverity {
        CRITICAL, HIGH, MEDIUM, LOW
    }

    // ==================== Analysis Classes ====================

    public static class SpfAnalysis {
        private final String domain;
        private String rawRecord;
        private boolean recordFound;
        private List<String> ip4Mechanisms = new ArrayList<>();
        private List<String> ip6Mechanisms = new ArrayList<>();
        private List<String> includes = new ArrayList<>();
        private boolean hasAMechanism;
        private boolean hasMxMechanism;
        private String redirect;
        private SpfPolicy policy;
        private int dnsLookupCount;
        private List<Issue<SpfIssue>> issues = new ArrayList<>();

        public SpfAnalysis(String domain) { this.domain = domain; }

        public String getDomain() { return domain; }
        public String getRawRecord() { return rawRecord; }
        public void setRawRecord(String rawRecord) { this.rawRecord = rawRecord; }
        public boolean isRecordFound() { return recordFound; }
        public void setRecordFound(boolean recordFound) { this.recordFound = recordFound; }
        public List<String> getIp4Mechanisms() { return ip4Mechanisms; }
        public void addIp4Mechanism(String ip) { ip4Mechanisms.add(ip); }
        public List<String> getIp6Mechanisms() { return ip6Mechanisms; }
        public void addIp6Mechanism(String ip) { ip6Mechanisms.add(ip); }
        public List<String> getIncludes() { return includes; }
        public void addInclude(String include) { includes.add(include); }
        public boolean isHasAMechanism() { return hasAMechanism; }
        public void setHasAMechanism(boolean hasAMechanism) { this.hasAMechanism = hasAMechanism; }
        public boolean isHasMxMechanism() { return hasMxMechanism; }
        public void setHasMxMechanism(boolean hasMxMechanism) { this.hasMxMechanism = hasMxMechanism; }
        public String getRedirect() { return redirect; }
        public void setRedirect(String redirect) { this.redirect = redirect; }
        public SpfPolicy getPolicy() { return policy; }
        public void setPolicy(SpfPolicy policy) { this.policy = policy; }
        public int getDnsLookupCount() { return dnsLookupCount; }
        public void setDnsLookupCount(int count) { this.dnsLookupCount = count; }
        public List<Issue<SpfIssue>> getIssues() { return issues; }
        public void addIssue(SpfIssue type, String message, IssueSeverity severity) {
            issues.add(new Issue<>(type, message, severity));
        }

        public boolean isValid() {
            return recordFound && issues.stream().noneMatch(i -> i.getSeverity() == IssueSeverity.CRITICAL);
        }
    }

    public static class DkimAnalysis {
        private final String domain;
        private final String selector;
        private String rawRecord;
        private boolean recordFound;
        private String publicKey;
        private String keyType;
        private int keySize;
        private String hashAlgorithm;
        private List<Issue<DkimIssue>> issues = new ArrayList<>();

        public DkimAnalysis(String domain, String selector) {
            this.domain = domain;
            this.selector = selector;
        }

        public String getDomain() { return domain; }
        public String getSelector() { return selector; }
        public String getRawRecord() { return rawRecord; }
        public void setRawRecord(String rawRecord) { this.rawRecord = rawRecord; }
        public boolean isRecordFound() { return recordFound; }
        public void setRecordFound(boolean recordFound) { this.recordFound = recordFound; }
        public String getPublicKey() { return publicKey; }
        public void setPublicKey(String publicKey) { this.publicKey = publicKey; }
        public String getKeyType() { return keyType; }
        public void setKeyType(String keyType) { this.keyType = keyType; }
        public int getKeySize() { return keySize; }
        public void setKeySize(int keySize) { this.keySize = keySize; }
        public String getHashAlgorithm() { return hashAlgorithm; }
        public void setHashAlgorithm(String hashAlgorithm) { this.hashAlgorithm = hashAlgorithm; }
        public List<Issue<DkimIssue>> getIssues() { return issues; }
        public void addIssue(DkimIssue type, String message, IssueSeverity severity) {
            issues.add(new Issue<>(type, message, severity));
        }

        public boolean isValid() {
            return recordFound && issues.stream().noneMatch(i -> i.getSeverity() == IssueSeverity.CRITICAL);
        }
    }

    public static class DmarcAnalysis {
        private final String domain;
        private String rawRecord;
        private boolean recordFound;
        private String policy;
        private String subdomainPolicy;
        private int percentage = 100;
        private String ruaEmail;
        private String rufEmail;
        private String dkimAlignment;
        private String spfAlignment;
        private List<Issue<DmarcIssue>> issues = new ArrayList<>();

        public DmarcAnalysis(String domain) { this.domain = domain; }

        public String getDomain() { return domain; }
        public String getRawRecord() { return rawRecord; }
        public void setRawRecord(String rawRecord) { this.rawRecord = rawRecord; }
        public boolean isRecordFound() { return recordFound; }
        public void setRecordFound(boolean recordFound) { this.recordFound = recordFound; }
        public String getPolicy() { return policy; }
        public void setPolicy(String policy) { this.policy = policy; }
        public String getSubdomainPolicy() { return subdomainPolicy; }
        public void setSubdomainPolicy(String subdomainPolicy) { this.subdomainPolicy = subdomainPolicy; }
        public int getPercentage() { return percentage; }
        public void setPercentage(int percentage) { this.percentage = percentage; }
        public String getRuaEmail() { return ruaEmail; }
        public void setRuaEmail(String ruaEmail) { this.ruaEmail = ruaEmail; }
        public String getRufEmail() { return rufEmail; }
        public void setRufEmail(String rufEmail) { this.rufEmail = rufEmail; }
        public String getDkimAlignment() { return dkimAlignment; }
        public void setDkimAlignment(String dkimAlignment) { this.dkimAlignment = dkimAlignment; }
        public String getSpfAlignment() { return spfAlignment; }
        public void setSpfAlignment(String spfAlignment) { this.spfAlignment = spfAlignment; }
        public List<Issue<DmarcIssue>> getIssues() { return issues; }
        public void addIssue(DmarcIssue type, String message, IssueSeverity severity) {
            issues.add(new Issue<>(type, message, severity));
        }

        public boolean isValid() {
            return recordFound && issues.stream().noneMatch(i -> i.getSeverity() == IssueSeverity.CRITICAL);
        }
    }

    public static class Issue<T extends Enum<T>> {
        private final T type;
        private final String message;
        private final IssueSeverity severity;

        public Issue(T type, String message, IssueSeverity severity) {
            this.type = type;
            this.message = message;
            this.severity = severity;
        }

        public T getType() { return type; }
        public String getMessage() { return message; }
        public IssueSeverity getSeverity() { return severity; }
    }

    // ==================== Report Class ====================

    public static class EmailAuthReport {
        private final String domain;
        private SpfAnalysis spfAnalysis;
        private DmarcAnalysis dmarcAnalysis;
        private List<DkimAnalysis> dkimAnalyses = new ArrayList<>();
        private List<DnsVerificationService.MxRecord> mxRecords = new ArrayList<>();
        private int overallScore;
        private List<String> recommendations = new ArrayList<>();

        public EmailAuthReport(String domain) { this.domain = domain; }

        public String getDomain() { return domain; }
        public SpfAnalysis getSpfAnalysis() { return spfAnalysis; }
        public void setSpfAnalysis(SpfAnalysis spfAnalysis) { this.spfAnalysis = spfAnalysis; }
        public DmarcAnalysis getDmarcAnalysis() { return dmarcAnalysis; }
        public void setDmarcAnalysis(DmarcAnalysis dmarcAnalysis) { this.dmarcAnalysis = dmarcAnalysis; }
        public List<DkimAnalysis> getDkimAnalyses() { return dkimAnalyses; }
        public void setDkimAnalyses(List<DkimAnalysis> dkimAnalyses) { this.dkimAnalyses = dkimAnalyses; }
        public List<DnsVerificationService.MxRecord> getMxRecords() { return mxRecords; }
        public void setMxRecords(List<DnsVerificationService.MxRecord> mxRecords) { this.mxRecords = mxRecords; }
        public int getOverallScore() { return overallScore; }
        public List<String> getRecommendations() { return recommendations; }

        public void calculateScore() {
            int score = 0;
            int maxScore = 100;

            // SPF (30 points)
            if (spfAnalysis != null && spfAnalysis.isRecordFound()) {
                score += 15;
                if (spfAnalysis.getPolicy() == SpfPolicy.FAIL) {
                    score += 15;
                } else if (spfAnalysis.getPolicy() == SpfPolicy.SOFTFAIL) {
                    score += 10;
                } else if (spfAnalysis.getPolicy() == SpfPolicy.NEUTRAL) {
                    score += 5;
                }
            }

            // DKIM (30 points)
            if (dkimAnalyses != null && !dkimAnalyses.isEmpty()) {
                DkimAnalysis bestDkim = dkimAnalyses.stream()
                        .filter(DkimAnalysis::isValid)
                        .max(Comparator.comparingInt(DkimAnalysis::getKeySize))
                        .orElse(null);

                if (bestDkim != null) {
                    score += 15;
                    if (bestDkim.getKeySize() >= 2048) {
                        score += 15;
                    } else if (bestDkim.getKeySize() >= 1024) {
                        score += 10;
                    }
                }
            }

            // DMARC (30 points)
            if (dmarcAnalysis != null && dmarcAnalysis.isRecordFound()) {
                score += 10;
                if ("reject".equals(dmarcAnalysis.getPolicy())) {
                    score += 15;
                } else if ("quarantine".equals(dmarcAnalysis.getPolicy())) {
                    score += 10;
                } else if ("none".equals(dmarcAnalysis.getPolicy())) {
                    score += 5;
                }
                if (dmarcAnalysis.getRuaEmail() != null) {
                    score += 5;
                }
            }

            // MX Records (10 points)
            if (mxRecords != null && !mxRecords.isEmpty()) {
                score += 10;
            }

            this.overallScore = Math.min(score, maxScore);
        }

        public void generateRecommendations() {
            recommendations.clear();

            // SPF recommendations
            if (spfAnalysis == null || !spfAnalysis.isRecordFound()) {
                recommendations.add("Add an SPF record to authorize mail servers for your domain.");
            } else {
                if (spfAnalysis.getPolicy() != SpfPolicy.FAIL) {
                    recommendations.add("Consider using '-all' (hard fail) in your SPF record for better security.");
                }
                if (spfAnalysis.getDnsLookupCount() > 7) {
                    recommendations.add("Reduce the number of 'include' mechanisms in your SPF record to stay under the 10 lookup limit.");
                }
            }

            // DKIM recommendations
            if (dkimAnalyses == null || dkimAnalyses.isEmpty() ||
                dkimAnalyses.stream().noneMatch(DkimAnalysis::isRecordFound)) {
                recommendations.add("Configure DKIM signing for your domain to improve deliverability.");
            } else {
                for (DkimAnalysis dkim : dkimAnalyses) {
                    if (dkim.isRecordFound() && dkim.getKeySize() < 2048) {
                        recommendations.add("Upgrade DKIM key for selector '" + dkim.getSelector() + "' to 2048 bits.");
                        break;
                    }
                }
            }

            // DMARC recommendations
            if (dmarcAnalysis == null || !dmarcAnalysis.isRecordFound()) {
                recommendations.add("Add a DMARC record to protect your domain from spoofing.");
            } else {
                if ("none".equals(dmarcAnalysis.getPolicy())) {
                    recommendations.add("Upgrade your DMARC policy from 'none' to 'quarantine' or 'reject'.");
                }
                if (dmarcAnalysis.getRuaEmail() == null) {
                    recommendations.add("Add a 'rua' address to receive DMARC aggregate reports.");
                }
                if (dmarcAnalysis.getPercentage() < 100) {
                    recommendations.add("Increase DMARC 'pct' to 100 to apply policy to all emails.");
                }
            }

            // MX recommendations
            if (mxRecords == null || mxRecords.isEmpty()) {
                recommendations.add("Add MX records if you want to receive email at this domain.");
            }
        }

        public String getScoreGrade() {
            if (overallScore >= 90) return "A";
            if (overallScore >= 80) return "B";
            if (overallScore >= 70) return "C";
            if (overallScore >= 60) return "D";
            return "F";
        }
    }
}
