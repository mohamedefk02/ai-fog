package edu.ai_fog.decision;

import org.json.simple.JSONArray;
import org.json.simple.JSONObject;
import org.json.simple.parser.JSONParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Gemini Decision 1 adapter. The API key stays in the process environment. */
public final class GeminiDecisionEngine implements DecisionEngine {
    public static final String DEFAULT_POLICY_INSTRUCTIONS =
            "Respect the task deadline and security requirements; lower estimated completion time is preferable.";
    private static final String ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/decisions";
    private final String apiKey;
    private final String model;
    private final String policyInstructions;
    private final HttpClient client;

    public GeminiDecisionEngine(String apiKey, String model) {
        this(apiKey, model, null);
    }

    public GeminiDecisionEngine(String apiKey, String model, String customSystemPrompt) {
        this.apiKey = apiKey;
        this.model = model == null || model.isBlank() ? "gemini-decision-1" : model;
        this.policyInstructions = sanitizePrompt(customSystemPrompt, DEFAULT_POLICY_INSTRUCTIONS);
        this.client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    }

    @Override
    public DecisionResult choose(TaskState task, List<Candidate> candidates, List<String> validActions) {
        long start = System.nanoTime();
        if (apiKey == null || apiKey.isBlank()) {
            return new DecisionResult("", "GEMINI_API_KEY is not configured", "unconfigured",
                    0, false);
        }
        try {
            JSONObject input = new JSONObject();
            input.put("task", taskJson(task));
            JSONArray candidateArray = new JSONArray();
            for (Candidate c : candidates) candidateArray.add(candidateJson(c));
            input.put("candidates", candidateArray);
            JSONArray actionArray = new JSONArray();
            actionArray.addAll(validActions);
            input.put("valid_actions", actionArray);

            JSONObject criteria = new JSONObject();
            for (Candidate c : candidates) {
                criteria.put(c.id(), "Feasible node. Estimated end-to-end completion "
                        + Math.round(c.estimatedCompletionMs()) + " ms; available CPU "
                        + Math.round(c.availableMips()) + " MIPS; available RAM "
                        + c.availableRamMb() + " MB; trusted=" + c.trusted()
                        + "; failure_risk=" + String.format(java.util.Locale.ROOT, "%.0f%%", c.failureRisk() * 100.0) + ".");
            }
            criteria.put("defer", "Do not place this task now.");
            JSONObject question = new JSONObject();
            question.put("type", "choice");
            question.put("instructions", "Choose exactly one valid action for this task. " + policyInstructions);
            question.put("criteria", criteria);
            JSONObject questions = new JSONObject();
            questions.put("placement", question);
            JSONObject payload = new JSONObject();
            payload.put("model", model);
            payload.put("input", input.toJSONString());
            payload.put("questions", questions);

            HttpRequest request = HttpRequest.newBuilder(URI.create(ENDPOINT))
                    .timeout(Duration.ofSeconds(5))
                    .header("x-goog-api-key", apiKey)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload.toJSONString()))
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            double elapsed = (System.nanoTime() - start) / 1_000_000.0;
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                return new DecisionResult("", "Gemini HTTP " + response.statusCode(), model,
                        elapsed, false);
            }
            JSONObject root = (JSONObject) new JSONParser().parse(response.body());
            JSONObject answers = (JSONObject) root.get("answers");
            JSONObject answer = answers == null ? null : (JSONObject) answers.get("placement");
            String selected = answer == null ? null : (String) answer.get("choice");
            boolean valid = selected != null && validActions.contains(selected);
            return new DecisionResult(selected == null ? "" : selected,
                    valid ? "Gemini Decision 1 choice" : "Gemini returned an unknown action",
                    model, elapsed, valid);
        } catch (Exception e) {
            double elapsed = (System.nanoTime() - start) / 1_000_000.0;
            return new DecisionResult("", e.getClass().getSimpleName() + ": " + e.getMessage(),
                    model, elapsed, false);
        }
    }

    private JSONObject taskJson(TaskState task) {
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

    private JSONObject candidateJson(Candidate candidate) {
        JSONObject result = new JSONObject();
        result.put("id", candidate.id());
        result.put("available_mips", candidate.availableMips());
        result.put("available_ram_mb", candidate.availableRamMb());
        result.put("estimated_completion_ms", candidate.estimatedCompletionMs());
        result.put("latency_ms", candidate.latencyMs());
        result.put("bandwidth_bytes_per_second", candidate.bandwidthBytesPerSecond());
        result.put("trusted", candidate.trusted());
        result.put("available", candidate.available());
        result.put("failure_risk", candidate.failureRisk());
        return result;
    }

    private static String sanitizePrompt(String customPrompt, String fallback) {
        if (customPrompt == null || customPrompt.isBlank()) return fallback;
        String cleaned = customPrompt.replaceAll("[\\p{Cntrl}&&[^\\n\\t]]", " ")
                .replaceAll("\\s+", " ").trim();
        if (cleaned.isEmpty()) return fallback;
        return cleaned.length() > 2000 ? cleaned.substring(0, 2000) : cleaned;
    }
}
