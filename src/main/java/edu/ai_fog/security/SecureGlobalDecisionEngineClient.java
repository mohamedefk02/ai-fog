package edu.ai_fog.security;

import edu.ai_fog.decision.GlobalDecisionEngine;
import edu.ai_fog.decision.GlobalProblem;
import org.json.simple.JSONArray;
import org.json.simple.JSONObject;
import org.json.simple.parser.JSONParser;

import javax.net.ssl.SSLParameters;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/** GlobalDecisionEngine transport using client-authenticated TLS to the local decision gateway. */
public final class SecureGlobalDecisionEngineClient implements GlobalDecisionEngine {
    private HttpClient client;
    private URI endpoint;

    public SecureGlobalDecisionEngineClient() {
        try {
            String password = required("AI_FOG_TLS_STORE_PASSWORD");
            Path identity = Path.of(required("AI_FOG_CLIENT_KEYSTORE"));
            Path trust = Path.of(required("AI_FOG_CLIENT_TRUSTSTORE"));
            String decisionUrl = System.getenv().getOrDefault("AI_FOG_GATEWAY_URL",
                    "https://127.0.0.1:9443/v1/decision");
            URI target = URI.create(System.getenv().getOrDefault("AI_FOG_GATEWAY_PLAN_URL",
                    planUrl(decisionUrl)));
            initialize(target, TlsSupport.clientContext(identity, trust, password.toCharArray()));
        } catch (Exception e) {
            throw new IllegalStateException("Cannot initialize mTLS global decision client: "
                    + e.getClass().getSimpleName(), e);
        }
    }

    public SecureGlobalDecisionEngineClient(URI endpoint, javax.net.ssl.SSLContext sslContext) {
        initialize(endpoint, sslContext);
    }

    private void initialize(URI target, javax.net.ssl.SSLContext sslContext) {
        try {
            endpoint = target;
            SSLParameters parameters = new SSLParameters();
            parameters.setProtocols(new String[]{"TLSv1.3", "TLSv1.2"});
            parameters.setEndpointIdentificationAlgorithm("HTTPS");
            client = HttpClient.newBuilder()
                    .sslContext(sslContext)
                    .sslParameters(parameters)
                    .connectTimeout(Duration.ofSeconds(2))
                    .build();
        } catch (Exception e) {
            throw new IllegalStateException("Cannot initialize mTLS global decision client: "
                    + e.getClass().getSimpleName(), e);
        }
    }

    @Override
    public Result choose(GlobalProblem problem) {
        long started = System.nanoTime();
        try {
            JSONObject payload = new JSONObject();
            JSONArray tasks = new JSONArray();
            for (GlobalProblem.Task task : problem.tasks()) tasks.add(taskJson(task));
            payload.put("tasks", tasks);
            JSONArray nodes = new JSONArray();
            for (GlobalProblem.Node node : problem.nodes()) nodes.add(nodeJson(node));
            payload.put("nodes", nodes);
            JSONArray options = new JSONArray();
            for (GlobalProblem.Option option : problem.options()) options.add(optionJson(option));
            payload.put("options", options);

            HttpRequest request = HttpRequest.newBuilder(endpoint)
                    .timeout(Duration.ofSeconds(16))
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload.toJSONString()))
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            double elapsed = (System.nanoTime() - started) / 1_000_000.0;
            if (response.statusCode() != 200) {
                return new Result("", Map.of(), "Decision gateway HTTP " + response.statusCode(),
                        "secure-gateway", elapsed, false);
            }
            JSONObject root = (JSONObject) new JSONParser().parse(response.body());
            String selected = string(root.get("selected_option"));
            Map<String, String> assignment = assignment(root.get("assignment"));
            String reason = string(root.get("reason"));
            String model = string(root.get("model"));
            boolean valid = Boolean.TRUE.equals(root.get("valid"));
            return new Result(selected, assignment, reason, model, elapsed, valid);
        } catch (Exception e) {
            double elapsed = (System.nanoTime() - started) / 1_000_000.0;
            return new Result("", Map.of(), "Secure gateway failure: " + e.getClass().getSimpleName(),
                    "secure-gateway", elapsed, false);
        }
    }

    private static JSONObject taskJson(GlobalProblem.Task task) {
        JSONObject result = new JSONObject();
        result.put("id", task.id());
        result.put("required_mips", task.requiredMips());
        result.put("ram_mb", task.ramMb());
        result.put("deadline_ms", task.deadlineMs());
        result.put("sensitive", task.sensitive());
        result.put("source_node", task.sourceNode());
        return result;
    }

    private static JSONObject nodeJson(GlobalProblem.Node node) {
        JSONObject result = new JSONObject();
        result.put("id", node.id());
        result.put("total_mips", node.totalMips());
        result.put("total_ram_mb", node.totalRamMb());
        result.put("trusted", node.trusted());
        result.put("available", node.available());
        result.put("failure_risk", node.failureRisk());
        return result;
    }

    private static JSONObject optionJson(GlobalProblem.Option option) {
        JSONObject result = new JSONObject();
        result.put("id", option.id());
        result.put("assignment", new JSONObject(option.assignment()));
        result.put("estimates_ms", new JSONObject(option.estimates()));
        return result;
    }

    private static Map<String, String> assignment(Object value) {
        Map<String, String> result = new LinkedHashMap<>();
        if (value instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (entry.getKey() instanceof String key && entry.getValue() instanceof String node) {
                    result.put(key, node);
                }
            }
        }
        return result;
    }

    private static String planUrl(String decisionUrl) {
        String suffix = "/v1/decision";
        if (decisionUrl.endsWith(suffix)) {
            return decisionUrl.substring(0, decisionUrl.length() - suffix.length()) + "/v1/plan";
        }
        return decisionUrl;
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException(name + " is not set");
        return value;
    }

    private static String string(Object value) { return value instanceof String s ? s : ""; }
}
