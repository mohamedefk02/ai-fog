package edu.ai_fog.decision;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Static global placement over all workload classes. Every candidate assignment is scored with
 * the shared estimate model, and cumulative CPU/RAM, trust, availability, and deadlines are
 * enforced. {@link #greedy()} reproduces the existing per-module heuristic when tasks are supplied
 * in module order. {@link #localSearch()} and {@link #oracle()} are stronger baselines.
 */
public final class GlobalPlanner {
    public static final String DEFER = "defer";
    private static final double EPSILON = 1e-9;

    public record Node(String id, double totalMips, long totalRamMb,
                       boolean trusted, boolean available, double failureRisk) {
        public Node(String id, double totalMips, long totalRamMb,
                    boolean trusted, boolean available) {
            this(id, totalMips, totalRamMb, trusted, available, 0.0);
        }
    }

    public record Task(String id, String sourceNode, int requiredMips, int ramMb,
                       long deadlineMs, boolean sensitive, double weight,
                       List<DecisionEngine.Candidate> candidates) { }

    public record Option(String id, Map<String, String> assignment,
                         Map<String, Double> estimates, double totalEstimate) { }

    public record Plan(Map<String, String> assignment, double score, String method) { }

    private final Map<String, Node> nodes;
    private final List<Task> tasks;

    public GlobalPlanner(Map<String, Node> nodes, List<Task> tasks) {
        this.nodes = new LinkedHashMap<>(nodes);
        this.tasks = List.copyOf(tasks);
    }

    public List<Task> tasks() { return tasks; }

    public Map<String, Node> nodes() { return Map.copyOf(nodes); }

    /** Greedy per-task choice: the existing heuristic baseline. */
    public Plan greedy() {
        Map<String, String> assignment = new LinkedHashMap<>();
        Map<String, Double> usedMips = new HashMap<>();
        Map<String, Long> usedRam = new HashMap<>();
        for (Task task : tasks) {
            String bestNode = DEFER;
            double bestEstimate = Double.POSITIVE_INFINITY;
            for (String nodeId : choices(task)) {
                Node node = nodes.get(nodeId);
                double mips = usedMips.getOrDefault(nodeId, 0.0) + task.requiredMips();
                long ram = usedRam.getOrDefault(nodeId, 0L) + task.ramMb();
                if (mips > node.totalMips() + EPSILON || ram > node.totalRamMb()) continue;
                double estimate = estimate(task, nodeId);
                if (estimate < bestEstimate) {
                    bestEstimate = estimate;
                    bestNode = nodeId;
                }
            }
            assignment.put(task.id(), bestNode);
            if (!DEFER.equals(bestNode)) {
                usedMips.merge(bestNode, (double) task.requiredMips(), Double::sum);
                usedRam.merge(bestNode, (long) task.ramMb(), Long::sum);
            }
        }
        return new Plan(assignment, score(assignment), "greedy");
    }

    /** Hill-climbing baseline: greedy followed by improving single moves and swaps. */
    public Plan localSearch() {
        Plan start = greedy();
        Map<String, String> assignment = new LinkedHashMap<>(start.assignment());
        double currentScore = start.score();
        if (Double.isInfinite(currentScore)) {
            List<Option> valid = options();
            if (valid.isEmpty()) return start;
            assignment = new LinkedHashMap<>(valid.get(0).assignment());
            currentScore = score(assignment);
        }
        boolean improved = true;
        while (improved) {
            improved = false;
            for (Task task : tasks) {
                for (String nodeId : choices(task)) {
                    if (nodeId.equals(assignment.get(task.id()))) continue;
                    Map<String, String> trial = new LinkedHashMap<>(assignment);
                    trial.put(task.id(), nodeId);
                    double trialScore = score(trial);
                    if (trialScore + EPSILON < currentScore) {
                        assignment = trial;
                        currentScore = trialScore;
                        improved = true;
                    }
                }
            }
            for (int i = 0; i < tasks.size(); i++) {
                for (int j = i + 1; j < tasks.size(); j++) {
                    String left = assignment.get(tasks.get(i).id());
                    String right = assignment.get(tasks.get(j).id());
                    if (left == null || right == null || left.equals(right)) continue;
                    Map<String, String> trial = new LinkedHashMap<>(assignment);
                    trial.put(tasks.get(i).id(), right);
                    trial.put(tasks.get(j).id(), left);
                    double trialScore = score(trial);
                    if (trialScore + EPSILON < currentScore) {
                        assignment = trial;
                        currentScore = trialScore;
                        improved = true;
                    }
                }
            }
        }
        return new Plan(new LinkedHashMap<>(assignment), currentScore, "local-search");
    }

    /** Exhaustive search over every valid combination. */
    public Plan oracle() {
        Plan best = null;
        for (Option option : options()) {
            if (best == null || option.totalEstimate() < best.score()) {
                best = new Plan(new LinkedHashMap<>(option.assignment()), option.totalEstimate(), "oracle");
            }
        }
        if (best == null) {
            Map<String, String> deferred = new LinkedHashMap<>();
            for (Task task : tasks) deferred.put(task.id(), DEFER);
            return new Plan(deferred, Double.POSITIVE_INFINITY, "oracle");
        }
        return best;
    }

    /** Enumerates every complete assignment that passes the shared hard constraints. */
    public List<Option> options() {
        List<Option> result = new ArrayList<>();
        collectOptions(0, new LinkedHashMap<>(), result);
        return result;
    }

    /** Projection used by the AI provider and the gateway; it omits internal candidate details. */
    public GlobalProblem problem() {
        List<GlobalProblem.Task> taskInfos = new ArrayList<>();
        for (Task task : tasks) {
            taskInfos.add(new GlobalProblem.Task(task.id(), task.requiredMips(), task.ramMb(),
                    task.deadlineMs(), task.sensitive(), task.sourceNode()));
        }
        List<GlobalProblem.Node> nodeInfos = new ArrayList<>();
        for (Node node : nodes.values()) {
            nodeInfos.add(new GlobalProblem.Node(node.id(), node.totalMips(),
                    node.totalRamMb(), node.trusted(), node.available(), node.failureRisk()));
        }
        List<GlobalProblem.Option> optionInfos = new ArrayList<>();
        for (Option option : options()) {
            optionInfos.add(new GlobalProblem.Option(option.id(), option.assignment(),
                    option.estimates()));
        }
        return new GlobalProblem(taskInfos, nodeInfos, optionInfos);
    }

    /** Returns the weighted completion score, or infinity when the assignment is infeasible. */
    public double score(Map<String, String> assignment) {
        Map<String, Double> usedMips = new HashMap<>();
        Map<String, Long> usedRam = new HashMap<>();
        double total = 0;
        for (Task task : tasks) {
            String nodeId = assignment.get(task.id());
            if (nodeId == null || DEFER.equals(nodeId)) return Double.POSITIVE_INFINITY;
            Node node = nodes.get(nodeId);
            if (node == null || !node.available()) return Double.POSITIVE_INFINITY;
            if (task.sensitive() && !node.trusted()) return Double.POSITIVE_INFINITY;
            if (task.requiredMips() > node.totalMips() + EPSILON
                    || task.ramMb() > node.totalRamMb()) return Double.POSITIVE_INFINITY;
            double estimate = estimate(task, nodeId);
            if (Double.isInfinite(estimate) || estimate > task.deadlineMs()) {
                return Double.POSITIVE_INFINITY;
            }
            usedMips.merge(nodeId, (double) task.requiredMips(), Double::sum);
            usedRam.merge(nodeId, (long) task.ramMb(), Long::sum);
            total += task.weight() * estimate;
        }
        for (Map.Entry<String, Double> entry : usedMips.entrySet()) {
            Node node = nodes.get(entry.getKey());
            if (node == null || entry.getValue() > node.totalMips() + EPSILON) {
                return Double.POSITIVE_INFINITY;
            }
        }
        for (Map.Entry<String, Long> entry : usedRam.entrySet()) {
            Node node = nodes.get(entry.getKey());
            if (node == null || entry.getValue() > node.totalRamMb()) {
                return Double.POSITIVE_INFINITY;
            }
        }
        return total;
    }

    public boolean valid(Map<String, String> assignment) {
        return !Double.isInfinite(score(assignment));
    }

    private void collectOptions(int index, Map<String, String> assignment, List<Option> result) {
        if (index == tasks.size()) {
            double score = score(assignment);
            if (!Double.isInfinite(score)) {
                Map<String, Double> estimates = estimates(assignment);
                result.add(new Option(optionId(assignment), new LinkedHashMap<>(assignment),
                        estimates, weightedTotal(estimates)));
            }
            return;
        }
        Task task = tasks.get(index);
        for (String nodeId : choices(task)) {
            assignment.put(task.id(), nodeId);
            collectOptions(index + 1, assignment, result);
            assignment.remove(task.id());
        }
    }

    private List<String> choices(Task task) {
        List<String> result = new ArrayList<>();
        for (DecisionEngine.Candidate candidate : task.candidates()) {
            Node node = nodes.get(candidate.id());
            if (node == null || !node.available()) continue;
            if (task.sensitive() && !node.trusted()) continue;
            if (task.requiredMips() > node.totalMips() + EPSILON
                    || task.ramMb() > node.totalRamMb()) continue;
            double estimate = candidate.estimatedCompletionMs();
            if (Double.isInfinite(estimate) || estimate > task.deadlineMs()) continue;
            result.add(candidate.id());
        }
        return result;
    }

    private double estimate(Task task, String nodeId) {
        for (DecisionEngine.Candidate candidate : task.candidates()) {
            if (candidate.id().equals(nodeId)) return candidate.estimatedCompletionMs();
        }
        return Double.POSITIVE_INFINITY;
    }

    private Map<String, Double> estimates(Map<String, String> assignment) {
        Map<String, Double> result = new LinkedHashMap<>();
        for (Task task : tasks) {
            result.put(task.id(), estimate(task, assignment.get(task.id())));
        }
        return result;
    }

    private double weightedTotal(Map<String, Double> estimates) {
        double total = 0;
        for (Task task : tasks) {
            Double estimate = estimates.get(task.id());
            if (estimate == null || Double.isInfinite(estimate)) {
                return Double.POSITIVE_INFINITY;
            }
            total += task.weight() * estimate;
        }
        return total;
    }

    private String optionId(Map<String, String> assignment) {
        StringBuilder builder = new StringBuilder();
        for (Task task : tasks) {
            if (builder.length() > 0) builder.append(';');
            builder.append(task.id()).append('=').append(assignment.get(task.id()));
        }
        return builder.toString();
    }
}
