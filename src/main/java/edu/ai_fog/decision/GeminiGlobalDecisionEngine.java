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
import java.util.Map;

/**
 * Gemini Decision 1 adapter for a complete global placement. The API key stays in the process
 * environment. The model chooses among feasible global assignments prepared by the planner.
 */
public final class GeminiGlobalDecisionEngine implements GlobalDecisionEngine {
    private static final String ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/decisions";
    private final String apiKey;
    private final String model;
    private final HttpClient client;

    public GeminiGlobalDecisionEngine(String apiKey, String model) {
        this.apiKey = apiKey;
        this.model = model == null || model.isBlank() ? "gemini-decision-1" : model;
        this.client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    }

    @Override
    public Result choose(GlobalProblem problem) {
        long start = System.nanoTime();
        if (apiKey == null || apiKey.isBlank()) {
            return new Result("", Map.of(), "GEMINI_API_KEY is not configured", "unconfigured",
                    0, false);
        }
        if (problem == null || problem.options().isEmpty()) {
            return new Result("", Map.of(), "No feasible global placement options", model, 0, false);
        }
        try {
            JSONObject input = new JSONObject();
            JSONArray taskArray = new JSONArray();
            for (GlobalProblem.Task task : problem.tasks()) taskArray.add(taskJson(task));
            input.put("tasks", taskArray);
            JSONArray nodeArray = new JSONArray();
            for (GlobalProblem.Node node : problem.nodes()) nodeArray.add(nodeJson(node));
            input.put("nodes", nodeArray);
            JSONArray optionArray = new JSONArray();
            for (GlobalProblem.Option option : problem.options()) optionArray.add(optionJson(option));
            input.put("options", optionArray);

            JSONObject criteria = new JSONObject();
            for (GlobalProblem.Option option : problem.options()) {
                criteria.put(option.id(), describe(problem, option));
            }
            JSONObject question = new JSONObject();
            question.put("type", "choice");
            question.put("instructions", "Choose exactly one complete placement option for all tasks. "
                    + "Every option already satisfies CPU, RAM, trust, availability, and deadline constraints. "
                    + "The objective is the lowest total estimated end-to-end completion time across all tasks; "
                    + "compare the option totals and choose the minimum. Do not optimize a single task in isolation.");
            question.put("criteria", criteria);
            JSONObject questions = new JSONObject();
            questions.put("plan", question);

            JSONObject payload = new JSONObject();
            payload.put("model", model);
            payload.put("input", input.toJSONString());
            payload.put("questions", questions);

            HttpRequest request = HttpRequest.newBuilder(URI.create(ENDPOINT))
                    .timeout(Duration.ofSeconds(15))
                    .header("x-goog-api-key", apiKey)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload.toJSONString()))
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            double elapsed = (System.nanoTime() - start) / 1_000_000.0;
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                return new Result("", Map.of(), "Gemini HTTP " + response.statusCode(), model,
                        elapsed, false);
            }
            JSONObject root = (JSONObject) new JSONParser().parse(response.body());
            JSONObject answers = (JSONObject) root.get("answers");
            JSONObject answer = answers == null ? null : (JSONObject) answers.get("plan");
            String selected = answer == null ? null : (String) answer.get("choice");
            GlobalProblem.Option option = problem.options().stream()
                    .filter(o -> o.id().equals(selected)).findFirst().orElse(null);
            if (option == null) {
                return new Result(selected == null ? "" : selected, Map.of(),
                        "Gemini returned an unknown global option", model, elapsed, false);
            }
            return new Result(option.id(), option.assignment(),
                    "Gemini global placement choice", model, elapsed, true);
        } catch (Exception e) {
            double elapsed = (System.nanoTime() - start) / 1_000_000.0;
            return new Result("", Map.of(), e.getClass().getSimpleName() + ": " + e.getMessage(),
                    model, elapsed, false);
        }
    }

    private JSONObject taskJson(GlobalProblem.Task task) {
        JSONObject result = new JSONObject();
        result.put("id", task.id());
        result.put("required_mips", task.requiredMips());
        result.put("ram_mb", task.ramMb());
        result.put("deadline_ms", task.deadlineMs());
        result.put("sensitive", task.sensitive());
        result.put("source_node", task.sourceNode());
        return result;
    }

    private JSONObject nodeJson(GlobalProblem.Node node) {
        JSONObject result = new JSONObject();
        result.put("id", node.id());
        result.put("total_mips", node.totalMips());
        result.put("total_ram_mb", node.totalRamMb());
        result.put("trusted", node.trusted());
        result.put("available", node.available());
        return result;
    }

    private JSONObject optionJson(GlobalProblem.Option option) {
        JSONObject result = new JSONObject();
        result.put("id", option.id());
        result.put("assignment", new JSONObject(option.assignment()));
        result.put("estimates_ms", new JSONObject(option.estimates()));
        return result;
    }

    private String describe(GlobalProblem problem, GlobalProblem.Option option) {
        StringBuilder builder = new StringBuilder();
        double total = 0;
        for (GlobalProblem.Task task : problem.tasks()) {
            double estimate = option.estimates().getOrDefault(task.id(), Double.NaN);
            total += estimate;
            if (builder.length() > 0) builder.append("; ");
            builder.append(task.id()).append(" -> ").append(option.assignment().get(task.id()))
                    .append(" (").append(Math.round(estimate)).append(" ms)");
        }
        builder.append(". Total estimated completion ").append(Math.round(total)).append(" ms.");
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String node : option.assignment().values()) counts.merge(node, 1, Integer::sum);
        if (!counts.isEmpty()) {
            builder.append(" Modules per node: ");
            boolean first = true;
            for (Map.Entry<String, Integer> entry : counts.entrySet()) {
                if (!first) builder.append(", ");
                first = false;
                builder.append(entry.getKey()).append('=').append(entry.getValue());
            }
            builder.append('.');
        }
        return builder.toString();
    }
}
