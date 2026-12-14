package edu.ai_fog.security;

import edu.ai_fog.decision.DecisionEngine;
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
import java.util.List;

/** DecisionEngine transport using client-authenticated TLS to the local decision gateway. */
public final class SecureDecisionEngineClient implements DecisionEngine {
    private HttpClient client;
    private URI endpoint;

    public SecureDecisionEngineClient() {
        try {
            String password = required("AI_FOG_TLS_STORE_PASSWORD");
            Path identity = Path.of(required("AI_FOG_CLIENT_KEYSTORE"));
            Path trust = Path.of(required("AI_FOG_CLIENT_TRUSTSTORE"));
            URI target = URI.create(System.getenv().getOrDefault("AI_FOG_GATEWAY_URL", "https://127.0.0.1:9443/v1/decision"));
            initialize(target, TlsSupport.clientContext(identity, trust, password.toCharArray()));
        } catch (Exception e) {
            throw new IllegalStateException("Cannot initialize mTLS decision client: " + e.getClass().getSimpleName(), e);
        }
    }

    public SecureDecisionEngineClient(URI endpoint, javax.net.ssl.SSLContext sslContext) {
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
            throw new IllegalStateException("Cannot initialize mTLS decision client: " + e.getClass().getSimpleName(), e);
        }
    }

    @Override
    public DecisionResult choose(TaskState task, List<Candidate> candidates, List<String> validActions) {
        long started = System.nanoTime();
        try {
            JSONObject input = new JSONObject();
            input.put("task", task(task));
            JSONArray nodes = new JSONArray();
            candidates.forEach(candidate -> nodes.add(candidate(candidate)));
            input.put("candidates", nodes);
            JSONArray actions = new JSONArray();
            actions.addAll(validActions);
            input.put("valid_actions", actions);
            HttpRequest request = HttpRequest.newBuilder(endpoint)
                    .timeout(Duration.ofSeconds(8))
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(input.toJSONString()))
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            double elapsed = (System.nanoTime() - started) / 1_000_000.0;
            if (response.statusCode() != 200) {
                return new DecisionResult("", "Decision gateway HTTP " + response.statusCode(),
                        "secure-gateway", elapsed, false, true);
            }
            JSONObject root = (JSONObject) new JSONParser().parse(response.body());
            String choice = string(root.get("selected_node"));
            String reason = string(root.get("reason"));
            String model = string(root.get("model"));
            boolean valid = Boolean.TRUE.equals(root.get("valid")) && validActions.contains(choice);
            boolean fallback = Boolean.TRUE.equals(root.get("fallback"));
            return new DecisionResult(choice, reason, model, elapsed, valid, fallback);
        } catch (Exception e) {
            double elapsed = (System.nanoTime() - started) / 1_000_000.0;
            return new DecisionResult("", "Secure gateway failure: " + e.getClass().getSimpleName(),
                    "secure-gateway", elapsed, false, true);
        }
    }

    private static JSONObject task(TaskState task) {
        JSONObject result = new JSONObject();
        result.put("id", task.id());
        result.put("cpu_length", task.cpuLength());
        result.put("required_mips", task.requiredMips());
        result.put("ram_mb", task.ramMb());
        result.put("data_bytes", task.dataBytes());
        result.put("deadline_ms", task.deadlineMs());
        result.put("sensitive", task.sensitive());
        result.put("source_node", task.sourceNode());
        return result;
    }

    private static JSONObject candidate(Candidate candidate) {
        JSONObject result = new JSONObject();
        result.put("id", candidate.id());
        result.put("available_mips", candidate.availableMips());
        result.put("available_ram_mb", candidate.availableRamMb());
        result.put("estimated_completion_ms", candidate.estimatedCompletionMs());
        result.put("latency_ms", candidate.latencyMs());
        result.put("bandwidth_bytes_per_second", candidate.bandwidthBytesPerSecond());
        result.put("trusted", candidate.trusted());
        result.put("available", candidate.available());
        return result;
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException(name + " is not set");
        return value;
    }

    private static String string(Object value) { return value instanceof String s ? s : ""; }
}
