package edu.ai_fog.decision;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Dependency-free checks for global enumeration, greedy, local search, and the oracle. */
public final class GlobalPlannerTest {
    private static int assertions;

    private GlobalPlannerTest() { }

    public static void main(String[] args) {
        GlobalPlanner planner = baseline(true);
        GlobalPlanner.Plan greedy = planner.greedy();
        GlobalPlanner.Plan oracle = planner.oracle();
        GlobalPlanner.Plan local = planner.localSearch();

        check("fog-a".equals(greedy.assignment().get("small")), "greedy places small on fog-a");
        check("fog-b".equals(greedy.assignment().get("compute")), "greedy places compute on fog-b");
        check("cloud".equals(greedy.assignment().get("data")), "greedy pushes data to cloud");
        check("fog-b".equals(oracle.assignment().get("data")), "oracle keeps data on fog-b");
        check("cloud".equals(oracle.assignment().get("compute")), "oracle moves compute to cloud");
        check(oracle.score() + 1e-6 < greedy.score(), "oracle improves on greedy");
        check(local.score() <= greedy.score() + 1e-6, "local search is not worse than greedy");
        check(local.score() <= oracle.score() + 1e-6, "local search reaches the optimum on the baseline");
        check(planner.options().size() > 1, "multiple valid global options are enumerated");
        check(planner.options().stream().allMatch(o -> planner.valid(o.assignment())), "every option is valid");
        check(planner.options().stream().anyMatch(o -> o.assignment().equals(oracle.assignment())),
                "oracle assignment is an enumerated option");
        check(planner.problem().tasks().size() == 4, "problem exposes all tasks");
        check(planner.problem().options().size() == planner.options().size(), "problem exposes every option");
        check(planner.problem().options().stream().allMatch(o -> o.estimates().size() == 4),
                "every option carries one estimate per task");

        Map<String, String> overloaded = new LinkedHashMap<>(oracle.assignment());
        overloaded.put("compute", "fog-b");
        check(!planner.valid(overloaded), "CPU capacity violation is rejected");

        Map<String, String> deferred = new LinkedHashMap<>(oracle.assignment());
        deferred.put("small", GlobalPlanner.DEFER);
        check(!planner.valid(deferred), "deferral is not a complete global assignment");

        GlobalPlanner untrusted = baseline(false);
        Map<String, String> untrustedData = new LinkedHashMap<>(untrusted.oracle().assignment());
        untrustedData.put("data", "fog-b");
        check(!untrusted.valid(untrustedData), "untrusted node is rejected for a sensitive task");

        GlobalPlanner fourNodes = withFogC();
        check(fourNodes.problem().nodes().size() == 4, "four-node problem includes fog-c");
        check(fourNodes.problem().nodes().stream().anyMatch(n -> "fog-c".equals(n.id()) && Math.abs(n.failureRisk() - 0.03) < 1e-9),
                "fog-c exposes its failure risk in global problem");
        check(fourNodes.options().stream().anyMatch(o -> "fog-c".equals(o.assignment().get("data"))),
                "global options include assignments using fog-c");
        check(fourNodes.oracle().score() <= fourNodes.greedy().score() + 1e-6,
                "four-node oracle is not worse than greedy");

        System.out.println("PASS GlobalPlannerTest: " + assertions + " assertions");
    }

    private static GlobalPlanner baseline(boolean trustedFogB) {
        Map<String, GlobalPlanner.Node> nodes = new LinkedHashMap<>();
        nodes.put("cloud", new GlobalPlanner.Node("cloud", 12_000, 16_384, true, true));
        nodes.put("fog-a", new GlobalPlanner.Node("fog-a", 2_500, 2_048, true, true));
        nodes.put("fog-b", new GlobalPlanner.Node("fog-b", 1_800, 1_536, trustedFogB, true));

        List<GlobalPlanner.Task> tasks = List.of(
                new GlobalPlanner.Task("small", "fog-a", 300, 256, 2_000, false, 1.0,
                        List.of(candidate("fog-a", 2_500, 2_048, 1_000.00),
                                candidate("fog-b", 1_800, 1_536, 1_092.07),
                                candidate("cloud", 12_000, 16_384, 1_050.24))),
                new GlobalPlanner.Task("compute", "fog-b", 1_500, 768, 30_000, false, 1.0,
                        List.of(candidate("fog-a", 2_500, 2_048, 20_115.96),
                                candidate("fog-b", 1_800, 1_536, 20_068.27),
                                candidate("cloud", 12_000, 16_384, 20_100.96))),
                new GlobalPlanner.Task("deadline", "fog-a", 500, 256, 1_500, false, 1.0,
                        List.of(candidate("fog-a", 2_500, 2_048, 1_000.00),
                                candidate("fog-b", 1_800, 1_536, 1_092.07),
                                candidate("cloud", 12_000, 16_384, 1_050.24))),
                new GlobalPlanner.Task("data", "fog-b", 600, 512, 7_000, true, 1.0,
                        List.of(candidate("fog-a", 2_500, 2_048, 3_075.00),
                                candidate("fog-b", 1_800, 1_536, 1_000.00),
                                candidate("cloud", 12_000, 16_384, 3_060.00))));
        return new GlobalPlanner(nodes, tasks);
    }

    private static GlobalPlanner withFogC() {
        Map<String, GlobalPlanner.Node> nodes = new LinkedHashMap<>();
        nodes.put("cloud", new GlobalPlanner.Node("cloud", 12_000, 16_384, true, true, 0.01));
        nodes.put("fog-a", new GlobalPlanner.Node("fog-a", 2_500, 2_048, true, true, 0.04));
        nodes.put("fog-b", new GlobalPlanner.Node("fog-b", 1_800, 1_536, true, true, 0.82));
        nodes.put("fog-c", new GlobalPlanner.Node("fog-c", 2_000, 1_536, true, true, 0.03));
        List<GlobalPlanner.Task> tasks = List.of(
                new GlobalPlanner.Task("small", "fog-a", 300, 256, 2_000, false, 1.0,
                        List.of(candidate("fog-a", 2_500, 2_048, 1_000.00),
                                candidate("fog-b", 1_800, 1_536, 1_092.07),
                                candidate("fog-c", 2_000, 1_536, 1_062.50),
                                candidate("cloud", 12_000, 16_384, 1_050.24))),
                new GlobalPlanner.Task("compute", "fog-b", 1_500, 768, 30_000, false, 1.0,
                        List.of(candidate("fog-a", 2_500, 2_048, 20_115.96),
                                candidate("fog-b", 1_800, 1_536, 20_068.27),
                                candidate("fog-c", 2_000, 1_536, 20_146.20),
                                candidate("cloud", 12_000, 16_384, 20_100.96))),
                new GlobalPlanner.Task("deadline", "fog-a", 500, 256, 1_500, false, 1.0,
                        List.of(candidate("fog-a", 2_500, 2_048, 1_000.00),
                                candidate("fog-b", 1_800, 1_536, 1_092.07),
                                candidate("fog-c", 2_000, 1_536, 1_062.50),
                                candidate("cloud", 12_000, 16_384, 1_050.24))),
                new GlobalPlanner.Task("data", "fog-b", 600, 512, 7_000, true, 1.0,
                        List.of(candidate("fog-a", 2_500, 2_048, 3_075.00),
                                candidate("fog-b", 1_800, 1_536, 1_000.00),
                                candidate("fog-c", 2_000, 1_536, 4_428.33),
                                candidate("cloud", 12_000, 16_384, 3_060.00))));
        return new GlobalPlanner(nodes, tasks);
    }

    private static DecisionEngine.Candidate candidate(String id, double mips, long ram,
                                                      double estimate) {
        return new DecisionEngine.Candidate(id, mips, ram, estimate, 10, 100_000, true, true);
    }

    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }
}
