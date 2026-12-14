package edu.ai_fog.security;

import edu.ai_fog.decision.DecisionEngine;
import javax.net.ssl.SSLParameters;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

public final class SecurityBoundaryTest {
    private static int assertions;

    public static void main(String[] args) throws Exception {
        String password = required("AI_FOG_TLS_STORE_PASSWORD");
        Path security = Path.of(".security").toAbsolutePath();
        Path audit = Path.of("build/security-audit-test.csv").toAbsolutePath();
        Files.deleteIfExists(audit);
        var serverTls = TlsSupport.context(security.resolve("gateway-identity.p12"),
                security.resolve("gateway-trust.p12"), password.toCharArray());
        var clientTls = TlsSupport.clientContext(security.resolve("simulator-identity.p12"),
                security.resolve("simulator-trust.p12"), password.toCharArray());
        DecisionEngine fakeProvider = (task, candidates, actions) -> new DecisionEngine.DecisionResult(
                candidates.getFirst().id(), "test provider choice", "test-provider", 2, true, false);

        try (SecureDecisionGateway gateway = new SecureDecisionGateway(0, serverTls, fakeProvider, audit)) {
            gateway.start();
            URI endpoint = URI.create("https://127.0.0.1:" + gateway.port() + SecureDecisionGateway.PATH);
            SecureDecisionEngineClient secureClient = new SecureDecisionEngineClient(endpoint, clientTls);
            DecisionEngine.DecisionResult valid = secureClient.choose(task(false), List.of(candidate(1200, 512, true)),
                    List.of("fog-a", "defer"));
            check(valid.valid() && "fog-a".equals(valid.selectedNode()), "mutually-authenticated TLS decision succeeds");

            DecisionEngine.DecisionResult ineligible = secureClient.choose(task(false), List.of(candidate(100, 512, true)),
                    List.of("fog-a", "defer"));
            check(!ineligible.valid(), "gateway blocks insufficient CPU candidate");

            DecisionEngine.DecisionResult untrusted = secureClient.choose(task(true), List.of(candidate(1200, 512, false)),
                    List.of("fog-a", "defer"));
            check(!untrusted.valid(), "gateway blocks untrusted candidate for sensitive task");

            DecisionEngine.Candidate tamperedEstimate = new DecisionEngine.Candidate("fog-a", 1200, 512,
                    400, 10, 100_000, true, true);
            DecisionEngine.DecisionResult estimateMismatch = secureClient.choose(task(false), List.of(tamperedEstimate),
                    List.of("fog-a", "defer"));
            check(!estimateMismatch.valid(), "gateway rejects a client-tampered completion estimate");

            HttpResponse<String> wrongPath = send(clientTls, URI.create(endpoint.toString() + "/extra"), "POST", "{}");
            check(wrongPath.statusCode() == 404, "application firewall rejects unapproved URL paths");
            HttpResponse<String> wrongMethod = send(clientTls, endpoint, "GET", "");
            check(wrongMethod.statusCode() == 405, "application firewall rejects unapproved methods");
            HttpResponse<String> invalidSchema = send(clientTls, endpoint, "POST", "{}");
            check(invalidSchema.statusCode() == 400, "application firewall rejects invalid JSON schema");
            HttpResponse<String> oversized = send(clientTls, endpoint, "POST", " ".repeat(20_000));
            check(oversized.statusCode() == 413, "application firewall rejects oversized request bodies");

            var noClientCertTls = TlsSupport.trustOnlyContext(security.resolve("simulator-trust.p12"), password.toCharArray());
            boolean unauthenticatedBlocked = false;
            try { send(noClientCertTls, endpoint, "POST", "{}"); }
            catch (Exception expected) { unauthenticatedBlocked = true; }
            check(unauthenticatedBlocked, "TLS handshake rejects clients without the trusted client certificate");
        }
        String auditText = Files.readString(audit);
        check(auditText.contains("accepted,decision_processed"), "accepted decision is audited");
        check(auditText.contains("rejected,candidate_ineligible"), "rejected placement input is audited");
        check(!auditText.contains("GEMINI_API_KEY"), "audit does not include provider secrets");
        System.out.println("PASS SecurityBoundaryTest: " + assertions + " assertions");
    }

    private static HttpResponse<String> send(javax.net.ssl.SSLContext tls, URI uri,
                                              String method, String body) throws Exception {
        SSLParameters ssl = new SSLParameters();
        ssl.setEndpointIdentificationAlgorithm("HTTPS");
        HttpClient client = HttpClient.newBuilder().sslContext(tls).sslParameters(ssl)
                .connectTimeout(Duration.ofSeconds(2)).build();
        HttpRequest.Builder request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(3));
        if ("POST".equals(method)) request.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body));
        else request.GET();
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static DecisionEngine.TaskState task(boolean sensitive) {
        return new DecisionEngine.TaskState("security-test", 100, 500, 256, 1024,
                500, sensitive, "fog-a");
    }

    private static DecisionEngine.Candidate candidate(double mips, long ram, boolean trusted) {
        return new DecisionEngine.Candidate("fog-a", mips, ram, 20.24, 10, 100_000,
                trusted, true);
    }

    private static void check(boolean condition, String label) {
        assertions++;
        if (!condition) throw new AssertionError(label);
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException(name + " is missing");
        return value;
    }
}
