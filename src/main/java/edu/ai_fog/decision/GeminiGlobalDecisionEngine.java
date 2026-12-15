package edu.ai_fog.decision;

import org.json.simple.JSONArray;
import org.json.simple.JSONObject;
import org.json.simple.parser.JSONParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Gemini Decision 1 adapter for a complete global placement. The API key stays in the process
 * environment. The model chooses among feasible global assignments prepared by the planner.
 */
public final class GeminiGlobalDecisionEngine implements GlobalDecisionEngine {
    public static final String DEFAULT_POLICY_INSTRUCTIONS =
            "The objective is the lowest total estimated end-to-end completion time across all tasks; "
            + "compare the option totals and choose the minimum. Do not optimize a single task in isolation.";
    private static final int MAX_MODEL_OPTIONS = 24;
    private static final String ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/decisions";
    private final String apiKey;
    private final String model;
    private final String policyInstructions;
    private final HttpClient client;

    public GeminiGlobalDecisionEngine(String apiKey, String model) {
        this(apiKey, model, null);
    }

    public GeminiGlobalDecisionEngine(String apiKey, String model, String customSystemPrompt) {
        this.apiKey = apiKey;
        this.model = model == null || model.isBlank() ? "gemini-decision-1" : model;
        this.policyInstructions = sanitizePrompt(customSystemPrompt, DEFAULT_POLICY_INSTRUCTIONS);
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
            Map<String, Double> riskByNode = riskMap(problem);
            List<ScoredOption> selectedOptions = selectCandidateOptions(problem, riskByNode, MAX_MODEL_OPTIONS);

            JSONObject input = new JSONObject();
            JSONArray taskArray = new JSONArray();
            for (GlobalProblem.Task task : problem.tasks()) taskArray.add(taskJson(task));
            input.put("tasks", taskArray);
            JSONArray nodeArray = new JSONArray();
            for (GlobalProblem.Node node : problem.nodes()) nodeArray.add(nodeJson(node));
            input.put("nodes", nodeArray);
            JSONArray optionArray = new JSONArray();
            for (ScoredOption scored : selectedOptions) optionArray.add(optionJson(scored));
            input.put("options", optionArray);

            JSONObject criteria = new JSONObject();
            for (ScoredOption scored : selectedOptions) {
                criteria.put(scored.option().id(), describe(problem, scored));
            }
            JSONObject question = new JSONObject();
            question.put("type", "choice");
            question.put("instructions", "Choose exactly one complete placement option for all tasks. "
                    + "Every option already satisfies CPU, RAM, trust, availability, and deadline constraints. "
                    + policyInstructions);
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
            GlobalProblem.Option option = selectedOptions.stream()
                    .map(ScoredOption::option)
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
        result.put("failure_risk", node.failureRisk());
        return result;
    }

    private JSONObject optionJson(ScoredOption scored) {
        GlobalProblem.Option option = scored.option();
        JSONObject result = new JSONObject();
        result.put("id", option.id());
        result.put("total_estimated_ms", Math.round(scored.totalMs()));
        result.put("max_failure_risk", Math.round(scored.maxRisk() * 100.0) / 100.0);
        result.put("avg_failure_risk", Math.round(scored.avgRisk() * 100.0) / 100.0);
        result.put("assignment", new JSONObject(option.assignment()));
        result.put("estimates_ms", new JSONObject(option.estimates()));
        return result;
    }

    private String describe(GlobalProblem problem, ScoredOption scored) {
        GlobalProblem.Option option = scored.option();
        StringBuilder builder = new StringBuilder();
        builder.append("Total estimated completion ").append(Math.round(scored.totalMs()))
                .append(" ms; max failure_risk ").append(Math.round(scored.maxRisk() * 100.0))
                .append("% (avg ").append(Math.round(scored.avgRisk() * 100.0)).append("%). Assignments: ");
        boolean first = true;
        for (GlobalProblem.Task task : problem.tasks()) {
            String assignedNode = option.assignment().get(task.id());
            double estimate = option.estimates().getOrDefault(task.id(), Double.NaN);
            if (!first) builder.append(", ");
            first = false;
            builder.append(task.id()).append("->").append(assignedNode)
                    .append(" (").append(Math.round(estimate)).append(" ms)");
        }
        builder.append('.');
        return builder.toString();
    }

    public static List<GlobalProblem.Option> pruneOptionsForPrompt(GlobalProblem problem, int limit) {
        return selectCandidateOptions(problem, riskMap(problem), limit).stream()
                .map(ScoredOption::option).toList();
    }

    private static Map<String, Double> riskMap(GlobalProblem problem) {
        Map<String, Double> riskByNode = new LinkedHashMap<>();
        for (GlobalProblem.Node node : problem.nodes()) {
            riskByNode.put(node.id(), node.failureRisk());
        }
        return riskByNode;
    }

    private static List<ScoredOption> selectCandidateOptions(
            GlobalProblem problem, Map<String, Double> riskByNode, int limit) {
        List<ScoredOption> all = new ArrayList<>(problem.options().size());
        for (GlobalProblem.Option option : problem.options()) {
            double total = 0.0;
            double maxRisk = 0.0;
            double riskSum = 0.0;
            int count = 0;
            for (Map.Entry<String, Double> entry : option.estimates().entrySet()) {
                total += entry.getValue();
                String nodeId = option.assignment().get(entry.getKey());
                double risk = riskByNode.getOrDefault(nodeId, 0.0);
                maxRisk = Math.max(maxRisk, risk);
                riskSum += risk;
                count++;
            }
            double avgRisk = count == 0 ? 0.0 : riskSum / count;
            all.add(new ScoredOption(option, total, maxRisk, avgRisk));
        }
        all.sort(Comparator.comparingDouble(ScoredOption::totalMs)
                .thenComparingDouble(ScoredOption::maxRisk)
                .thenComparingDouble(ScoredOption::avgRisk));

        List<ScoredOption> chosen = new ArrayList<>();
        Set<String> seenIds = new LinkedHashSet<>();
        double bestMaxRisk = Double.POSITIVE_INFINITY;
        double bestAvgRisk = Double.POSITIVE_INFINITY;
        for (ScoredOption item : all) {
            boolean paretoImproved = item.maxRisk() < bestMaxRisk - 1e-9
                    || (Math.abs(item.maxRisk() - bestMaxRisk) <= 1e-9 && item.avgRisk() < bestAvgRisk - 1e-9);
            if (paretoImproved) {
                chosen.add(item);
                seenIds.add(item.option().id());
                bestMaxRisk = Math.min(bestMaxRisk, item.maxRisk());
                bestAvgRisk = Math.min(bestAvgRisk, item.avgRisk());
                if (chosen.size() >= limit) break;
            }
        }
        for (ScoredOption item : all) {
            if (chosen.size() >= limit) break;
            if (seenIds.add(item.option().id())) {
                chosen.add(item);
            }
        }
        chosen.sort(Comparator.comparingDouble(ScoredOption::totalMs)
                .thenComparingDouble(ScoredOption::maxRisk)
                .thenComparingDouble(ScoredOption::avgRisk));
        return chosen;
    }

    private record ScoredOption(GlobalProblem.Option option, double totalMs, double maxRisk, double avgRisk) { }

    private static String sanitizePrompt(String customPrompt, String fallback) {
        if (customPrompt == null || customPrompt.isBlank()) return fallback;
        String cleaned = customPrompt.replaceAll("[\\p{Cntrl}&&[^\\n\\t]]", " ")
                .replaceAll("\\s+", " ").trim();
        if (cleaned.isEmpty()) return fallback;
        return cleaned.length() > 2000 ? cleaned.substring(0, 2000) : cleaned;
    }
}
