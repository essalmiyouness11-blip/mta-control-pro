package com.agency.mtacontrol.service;

import java.util.*;
import java.util.regex.Pattern;

/**
 * Maps raw exception messages to user-friendly error descriptions with actionable fix suggestions.
 */
public final class ErrorSuggestionEngine {
    private ErrorSuggestionEngine() {}

    public static class ErrorSuggestion {
        public final String title;
        public final String description;
        public final List<String> suggestions;
        public final String category;

        public ErrorSuggestion(String title, String description, String category, String... suggestions) {
            this.title = title;
            this.description = description;
            this.category = category;
            this.suggestions = List.of(suggestions);
        }

        public String format() {
            StringBuilder sb = new StringBuilder();
            sb.append(title).append("\n").append(description).append("\n");
            if (!suggestions.isEmpty()) {
                sb.append("Suggested fixes:\n");
                for (int i = 0; i < suggestions.size(); i++) {
                    sb.append("  ").append(i + 1).append(". ").append(suggestions.get(i)).append("\n");
                }
            }
            return sb.toString();
        }
    }

    private static final List<ErrorPattern> PATTERNS = new ArrayList<>();

    static {
        add("Auth fail", "SSH Authentication Failed",
            "The SSH credentials were rejected by the server.", "SSH",
            "Check that the username is correct (usually 'root' or 'ubuntu')",
            "Verify the SSH key or password is correct",
            "Check SSH Credentials in Operations > SSH Credentials");

        add("Connection refused", "Connection Refused",
            "The server actively refused the connection.", "NETWORK",
            "Verify the server is running and accessible",
            "Check that SSH (port 22) is open in the security group/firewall",
            "Verify the IP address is correct");

        add("Connection timed out|ConnectException.*timed out|SocketTimeoutException",
            "Connection Timed Out",
            "The server did not respond within the timeout period.", "NETWORK",
            "Check if the server is running (EC2 console shows 'running')",
            "Verify the security group allows inbound SSH (port 22)",
            "Check if a VPN or proxy is blocking the connection");

        add("UnknownHostException|No such host|Name or service not known",
            "Host Not Found",
            "The hostname could not be resolved to an IP address.", "DNS",
            "Check that the hostname/IP is correct",
            "Verify DNS is working (try pinging the hostname)");

        add("No route to host", "No Route to Host",
            "The network path to the server is unavailable.", "NETWORK",
            "Check if the server is in a different VPC/subnet",
            "Verify VPN or Direct Connect is active");

        add("security token.*expired|ExpiredTokenException|RequestExpired",
            "AWS Session Expired",
            "Your AWS security token has expired.", "AUTH",
            "Click the MFA icon in the header to refresh your session",
            "Re-enter your MFA code to get new temporary credentials");

        add("AccessDeniedException|AccessDenied|UnauthorizedAccess|not authorized",
            "Access Denied",
            "Your AWS credentials do not have permission for this operation.", "AUTH",
            "Verify your IAM user/role has the required permissions",
            "Check the IAM policy for ec2:*, route53:*");

        add("RequestLimitExceeded|Throttling|Rate exceeded|TooManyRequestsException",
            "API Rate Limit Exceeded",
            "Too many requests sent to AWS in a short period.", "AWS",
            "Wait 30-60 seconds and try again",
            "Reduce the number of concurrent operations");

        add("maximum number of addresses|AddressLimitExceeded",
            "Elastic IP Limit Reached",
            "Your AWS account has reached the maximum number of Elastic IPs.", "AWS",
            "Release unused Elastic IPs first",
            "Request a limit increase via AWS Support Center");

        add("InvalidAddress.NotFound|does not exist",
            "Resource Not Found",
            "The specified resource was not found.", "AWS",
            "The resource may have been deleted or released",
            "Refresh the data to get the latest state");

        add("javax.naming.NameNotFoundException|NXDOMAIN|Name not found",
            "DNS Record Not Found",
            "The DNS record does not exist yet.", "DNS",
            "DNS changes can take 5-300 seconds to propagate",
            "Verify the record was created at your DNS provider",
            "Try checking again in a few minutes");

        add("javax.naming.CommunicationException|DNS.*timeout",
            "DNS Lookup Timeout",
            "The DNS server did not respond in time.", "DNS",
            "DNS propagation may still be in progress",
            "Try again in 30-60 seconds");

        add("SERVFAIL|Server failure",
            "DNS Server Error",
            "The authoritative DNS server returned an error.", "DNS",
            "Check the DNS zone configuration at your provider",
            "Verify the domain's nameservers are correctly configured");

        add("pmta.*not found|command not found.*pmta|No such file.*pmta",
            "PowerMTA Not Installed",
            "PowerMTA does not appear to be installed on this server.", "CONFIG",
            "Install PowerMTA on the server before configuring DKIM",
            "Check the installation path (/usr/sbin/pmta or /opt/pmta/)");

        add("OutOfMemoryError|Java heap space",
            "Out of Memory",
            "The application ran out of memory.", "CONFIG",
            "Close unused dialogs and panels",
            "Restart the application");

        add("SSLHandshakeException|PKIX path|certificate",
            "SSL/TLS Certificate Error",
            "The server's SSL certificate could not be verified.", "NETWORK",
            "Check if the server's SSL certificate has expired",
            "Verify the certificate chain is complete");
    }

    public static ErrorSuggestion suggest(Throwable ex) {
        return suggest(ex.getClass().getSimpleName() + ": " + ex.getMessage());
    }

    public static ErrorSuggestion suggest(String errorMessage) {
        if (errorMessage == null) return null;
        for (ErrorPattern pattern : PATTERNS) {
            if (pattern.matches(errorMessage)) {
                return pattern.suggestion;
            }
        }
        return null;
    }

    public static String friendly(String errorMessage) {
        ErrorSuggestion s = suggest(errorMessage);
        return s != null ? s.title + " — " + s.suggestions.get(0) : errorMessage;
    }

    public static String friendly(Throwable ex) {
        return friendly(ex.getClass().getSimpleName() + ": " + ex.getMessage());
    }

    private static void add(String regex, String title, String desc, String cat, String... suggestions) {
        PATTERNS.add(new ErrorPattern(Pattern.compile(regex, Pattern.CASE_INSENSITIVE),
            new ErrorSuggestion(title, desc, cat, suggestions)));
    }

    private static class ErrorPattern {
        final Pattern pattern;
        final ErrorSuggestion suggestion;
        ErrorPattern(Pattern p, ErrorSuggestion s) { this.pattern = p; this.suggestion = s; }
        boolean matches(String msg) { return pattern.matcher(msg).find(); }
    }
}
