package edu.ai_fog.security;

import edu.ai_fog.decision.DecisionEngine;
import edu.ai_fog.decision.GeminiGlobalDecisionEngine;
import edu.ai_fog.decision.GlobalDecisionEngine;
import edu.ai_fog.decision.GlobalPlanner;
import edu.ai_fog.decision.GlobalProblem;
import javax.net.ssl.SSLParameters;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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
                candidates.getFirst().id(), "test provider choice", "test-provider", 2, true);
        GlobalDecisionEngine fakeGlobal = problem -> {
            GlobalProblem.Option option = problem.options().get(0);
            return new GlobalDecisionEngine.Result(option.id(), option.assignment(),
                    "test global choice", "test-global", 3, true);
        };

        try (SecureDecisionGateway gateway = new SecureDecisionGateway(0, serverTls,
                fakeProvider, fakeGlobal, audit)) {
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

            DecisionEngine.Candidate invalidRisk = new DecisionEngine.Candidate("fog-c", 1200, 512,
                    20.24, 10, 100_000, true, true, 1.5);
            DecisionEngine.DecisionResult riskRejected = secureClient.choose(task(false), List.of(invalidRisk),
                    List.of("fog-c", "defer"));
            check(!riskRejected.valid(), "gateway rejects out-of-range failure_risk");

            DecisionEngine.DecisionResult fogCValid = secureClient.choose(task(false),
                    List.of(new DecisionEngine.Candidate("fog-c", 1200, 512, 20.24, 10, 100_000, true, true, 0.03)),
                    List.of("fog-c", "defer"));
            check(fogCValid.valid() && "fog-c".equals(fogCValid.selectedNode()),
                    "gateway accepts fog-c candidate with valid failure_risk");

            HttpResponse<String> wrongPath = send(clientTls, URI.create(endpoint.toString() + "/extra"), "POST", "{}");
            check(wrongPath.statusCode() == 404, "application firewall rejects unapproved URL paths");
            HttpResponse<String> wrongMethod = send(clientTls, endpoint, "GET", "");
            check(wrongMethod.statusCode() == 405, "application firewall rejects unapproved methods");
            HttpResponse<String> invalidSchema = send(clientTls, endpoint, "POST", "{}");
            check(invalidSchema.statusCode() == 400, "application firewall rejects invalid JSON schema");
            HttpResponse<String> oversized = send(clientTls, endpoint, "POST", " ".repeat(20_000));
            check(oversized.statusCode() == 413, "application firewall rejects oversized request bodies");

            URI planEndpoint = URI.create("https://127.0.0.1:" + gateway.port() + SecureDecisionGateway.PLAN_PATH);
            SecureGlobalDecisionEngineClient planClient = new SecureGlobalDecisionEngineClient(planEndpoint, clientTls);
            GlobalDecisionEngine.Result plan = planClient.choose(globalProblem(true));
            check(plan.valid() && "fog-a".equals(plan.assignment().get("t1")),
                    "mutually-authenticated global plan succeeds");
            GlobalDecisionEngine.Result blockedPlan = planClient.choose(globalProblem(false));
            check(!blockedPlan.valid(), "gateway blocks an infeasible global option");
            HttpResponse<String> planSchema = send(clientTls, planEndpoint, "POST", "{}");
            check(planSchema.statusCode() == 400, "plan firewall rejects invalid JSON schema");
            HttpResponse<String> planOversized = send(clientTls, planEndpoint, "POST", " ".repeat(600_000));
            check(planOversized.statusCode() == 413, "plan firewall rejects oversized request bodies");

            GlobalProblem fourNodePlan = new GlobalProblem(
                    List.of(new GlobalProblem.Task("t1", 500, 256, 1_000, false, "fog-a")),
                    List.of(
                            new GlobalProblem.Node("cloud", 12_000, 16_384, true, true, 0.01),
                            new GlobalProblem.Node("fog-a", 2_500, 2_048, true, true, 0.04),
                            new GlobalProblem.Node("fog-b", 1_800, 1_536, true, true, 0.82),
                            new GlobalProblem.Node("fog-c", 2_000, 1_536, true, true, 0.03)),
                    List.of(new GlobalProblem.Option("t1=fog-c", Map.of("t1", "fog-c"), Map.of("t1", 25.0))));
            GlobalDecisionEngine.Result fourNodeResult = planClient.choose(fourNodePlan);
            check(fourNodeResult.valid() && "fog-c".equals(fourNodeResult.assignment().get("t1")),
                    "plan endpoint accepts 4 nodes including fog-c and failure_risk");

            var noClientCertTls = TlsSupport.trustOnlyContext(security.resolve("simulator-trust.p12"), password.toCharArray());
            boolean unauthenticatedBlocked = false;
            try { send(noClientCertTls, endpoint, "POST", "{}"); }
            catch (Exception expected) { unauthenticatedBlocked = true; }
            check(unauthenticatedBlocked, "TLS handshake rejects clients without the trusted client certificate");
        }
        String auditText = Files.readString(audit);
        check(auditText.contains("accepted,decision_processed"), "accepted decision is audited");
        check(auditText.contains("rejected,candidate_ineligible"), "rejected placement input is audited");
        check(auditText.contains("rejected,failure_risk_range"), "rejected out-of-range failure_risk is audited");
        check(auditText.contains("rejected,option_deadline_miss"), "rejected global option is audited");
        check(!auditText.contains("GEMINI_API_KEY"), "audit does not include provider secrets");
        verifyGlobalOptionPruning();
        System.out.println("PASS SecurityBoundaryTest: " + assertions + " assertions");
    }

    private static void verifyGlobalOptionPruning() {
        Map<String, GlobalPlanner.Node> nodes = new LinkedHashMap<>();
        nodes.put("cloud", new GlobalPlanner.Node("cloud", 12_000, 16_384, true, true, 0.01));
        nodes.put("fog-a", new GlobalPlanner.Node("fog-a", 2_500, 2_048, true, true, 0.04));
        nodes.put("fog-b", new GlobalPlanner.Node("fog-b", 1_800, 1_536, true, true, 0.82));
        nodes.put("fog-c", new GlobalPlanner.Node("fog-c", 2_000, 1_536, true, true, 0.03));
        List<GlobalPlanner.Task> tasks = List.of(
                new GlobalPlanner.Task("small", "fog-c", 300, 256, 2_000, false, 1.0,
                        List.of(new DecisionEngine.Candidate("fog-c", 2_000, 1_536, 1000, 0, 80_000, true, true, 0.03),
                                new DecisionEngine.Candidate("cloud", 12_000, 16_384, 1050, 35, 80_000, true, true, 0.01),
                                new DecisionEngine.Candidate("fog-a", 2_500, 2_048, 1080, 55, 80_000, true, true, 0.04),
                                new DecisionEngine.Candidate("fog-b", 1_800, 1_536, 1120, 95, 60_000, true, true, 0.82))),
                new GlobalPlanner.Task("compute", "fog-b", 1_500, 768, 30_000, false, 1.0,
                        List.of(new DecisionEngine.Candidate("fog-b", 1_800, 1_536, 20068, 0, 60_000, true, true, 0.82),
                                new DecisionEngine.Candidate("cloud", 12_000, 16_384, 20100, 60, 60_000, true, true, 0.01),
                                new DecisionEngine.Candidate("fog-a", 2_500, 2_048, 20140, 80, 60_000, true, true, 0.04),
                                new DecisionEngine.Candidate("fog-c", 2_000, 1_536, 20160, 95, 60_000, true, true, 0.03))),
                new GlobalPlanner.Task("deadline", "fog-a", 500, 256, 1_500, false, 1.0,
                        List.of(new DecisionEngine.Candidate("fog-a", 2_500, 2_048, 1000, 0, 100_000, true, true, 0.04),
                                new DecisionEngine.Candidate("cloud", 12_000, 16_384, 1050, 20, 100_000, true, true, 0.01),
                                new DecisionEngine.Candidate("fog-c", 2_000, 1_536, 1070, 55, 80_000, true, true, 0.03),
                                new DecisionEngine.Candidate("fog-b", 1_800, 1_536, 1100, 80, 60_000, true, true, 0.82))),
                new GlobalPlanner.Task("data", "fog-b", 600, 512, 7_000, true, 1.0,
                        List.of(new DecisionEngine.Candidate("fog-b", 1_800, 1_536, 1000, 0, 60_000, true, true, 0.82),
                                new DecisionEngine.Candidate("cloud", 12_000, 16_384, 4393, 60, 60_000, true, true, 0.01),
                                new DecisionEngine.Candidate("fog-a", 2_500, 2_048, 4413, 80, 60_000, true, true, 0.04),
                                new DecisionEngine.Candidate("fog-c", 2_000, 1_536, 4428, 95, 60_000, true, true, 0.03))));
        GlobalPlanner planner = new GlobalPlanner(nodes, tasks);
        GlobalProblem problem = planner.problem();
        check(problem.options().size() > 24, "four-node problem has more than 24 raw options");
        List<GlobalProblem.Option> pruned = GeminiGlobalDecisionEngine.pruneOptionsForPrompt(problem, 24);
        check(pruned.size() == 24, "model option list is capped at 24");
        String oracleId = planner.oracle().assignment().toString();
        check(pruned.stream().anyMatch(o -> o.assignment().toString().equals(oracleId)),
                "pruned options always preserve the latency oracle optimum");
        check(pruned.stream().anyMatch(o -> !"fog-b".equals(o.assignment().get("data"))
                        && !"fog-b".equals(o.assignment().get("compute"))
                        && !"fog-b".equals(o.assignment().get("small"))
                        && !"fog-b".equals(o.assignment().get("deadline"))),
                "pruned options preserve a low-risk Pareto trade-off avoiding fog-b");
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

    private static GlobalProblem globalProblem(boolean feasible) {
        GlobalProblem.Task task = new GlobalProblem.Task("t1", 500, 256, 1_000, false, "fog-a");
        GlobalProblem.Node node = new GlobalProblem.Node("fog-a", 1_200, 512, true, true, 0.04);
        Map<String, String> assignment = Map.of("t1", "fog-a");
        Map<String, Double> estimates = Map.of("t1", feasible ? 20.0 : 2_000.0);
        return new GlobalProblem(List.of(task), List.of(node),
                List.of(new GlobalProblem.Option("t1=fog-a", assignment, estimates)));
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
