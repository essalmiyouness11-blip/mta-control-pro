package com.agency.mtacontrol.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.net.ssl.*;
import java.io.*;
import java.net.*;
import java.security.cert.X509Certificate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;

/**
 * Tests SMTP connectivity, EHLO handshake, STARTTLS support, and TLS certificates.
 */
public class SmtpConnectionTester {
    private static final Logger log = LoggerFactory.getLogger(SmtpConnectionTester.class);
    private static final int DEFAULT_TIMEOUT = 10000; // 10 seconds

    public static class SmtpTestResult {
        public String host;
        public int port;
        public boolean portOpen;
        public boolean ehloSuccess;
        public String ehloResponse;
        public boolean starttlsSupported;
        public boolean tlsConnected;
        public String tlsCertSubject;
        public LocalDateTime tlsCertExpiry;
        public boolean tlsCertValid;
        public String banner;
        public String error;
        public long latencyMs;
        public List<String> supportedExtensions = new ArrayList<>();

        public boolean isHealthy() {
            return portOpen && ehloSuccess;
        }

        public String getSummary() {
            if (error != null) return "Failed: " + error;
            StringBuilder sb = new StringBuilder();
            sb.append(portOpen ? "Port open" : "Port closed");
            if (ehloSuccess) sb.append(", EHLO OK");
            if (starttlsSupported) sb.append(", STARTTLS");
            if (tlsConnected) sb.append(", TLS OK");
            if (tlsCertExpiry != null) {
                long daysLeft = java.time.Duration.between(LocalDateTime.now(), tlsCertExpiry).toDays();
                sb.append(", Cert: ").append(daysLeft).append("d left");
            }
            sb.append(" (").append(latencyMs).append("ms)");
            return sb.toString();
        }
    }

    /**
     * Test SMTP connection to a server.
     */
    public SmtpTestResult testConnection(String host, int port) {
        SmtpTestResult result = new SmtpTestResult();
        result.host = host;
        result.port = port;
        long start = System.currentTimeMillis();

        try (Socket socket = new Socket()) {
            // Test port connectivity
            socket.connect(new InetSocketAddress(host, port), DEFAULT_TIMEOUT);
            socket.setSoTimeout(DEFAULT_TIMEOUT);
            result.portOpen = true;

            BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream()));
            PrintWriter writer = new PrintWriter(socket.getOutputStream(), true);

            // Read banner
            result.banner = reader.readLine();

            // Send EHLO
            writer.println("EHLO mta-control-center-preview.local");
            String line;
            StringBuilder ehloResponse = new StringBuilder();
            while ((line = reader.readLine()) != null) {
                ehloResponse.append(line).append("\n");
                if (line.contains("STARTTLS")) result.starttlsSupported = true;
                result.supportedExtensions.add(line);
                if (line.startsWith("250 ")) break; // Last line of EHLO response
            }
            result.ehloResponse = ehloResponse.toString();
            result.ehloSuccess = ehloResponse.length() > 0;

            // Test STARTTLS if supported
            if (result.starttlsSupported) {
                writer.println("STARTTLS");
                String starttlsResponse = reader.readLine();
                if (starttlsResponse != null && starttlsResponse.startsWith("220")) {
                    try {
                        SSLContext sslContext = SSLContext.getInstance("TLS");
                        sslContext.init(null, new TrustManager[]{new X509TrustManager() {
                            public X509Certificate[] getAcceptedIssuers() { return null; }
                            public void checkClientTrusted(X509Certificate[] certs, String authType) {}
                            public void checkServerTrusted(X509Certificate[] certs, String authType) {}
                        }}, new java.security.SecureRandom());

                        SSLSocket sslSocket = (SSLSocket) sslContext.getSocketFactory()
                            .createSocket(socket, host, port, true);
                        sslSocket.startHandshake();
                        result.tlsConnected = true;

                        // Get certificate info
                        java.security.cert.Certificate[] certs = sslSocket.getSession().getPeerCertificates();
                        if (certs.length > 0 && certs[0] instanceof X509Certificate) {
                            X509Certificate x509 = (X509Certificate) certs[0];
                            result.tlsCertSubject = x509.getSubjectX500Principal().getName();
                            result.tlsCertExpiry = x509.getNotAfter().toInstant()
                                .atZone(ZoneId.systemDefault()).toLocalDateTime();
                            result.tlsCertValid = x509.getNotAfter().after(new java.util.Date());
                        }
                    } catch (Exception e) {
                        log.debug("TLS handshake failed for {}:{}: {}", host, port, e.getMessage());
                    }
                }
            }

            // Send QUIT
            writer.println("QUIT");

        } catch (ConnectException e) {
            result.error = "Connection refused — port " + port + " may be blocked";
        } catch (SocketTimeoutException e) {
            result.error = "Connection timed out — host unreachable or port blocked";
        } catch (UnknownHostException e) {
            result.error = "Host not found: " + host;
        } catch (Exception e) {
            result.error = e.getMessage();
        }

        result.latencyMs = System.currentTimeMillis() - start;
        return result;
    }

    /**
     * Test common SMTP ports (25, 587, 465).
     */
    public List<SmtpTestResult> testAllPorts(String host) {
        List<SmtpTestResult> results = new ArrayList<>();
        for (int port : new int[]{25, 587, 465}) {
            results.add(testConnection(host, port));
        }
        return results;
    }
}
