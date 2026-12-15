# Final presentation outline

1. **Problem and research question** — task placement across nearby fog, second fog, and cloud; deadline, resource, and trust tradeoffs.
2. **System architecture** — show the README Mermaid diagram; identify Student 1's simulation work and Student 2's decision/evaluation work.
3. **Simulator and workload** — iFogSim2 version/source, topology, node resources, task classes, arrivals, deadlines, sensitive task.
4. **Placement policies** — cloud-only, greedy minimum-estimate heuristic, per-task bounded-choice AI, global local-search/oracle baselines, and whole-assignment global AI; all with independent constraint filtering.
5. **Network and security scenarios** — latency/bandwidth changes; simulated Fog/Cloud trust eligibility; real local mTLS between simulator and decision gateway; request filtering after TLS; limits (no Fog/Cloud TLS, OS firewall rule, or packet capture).
6. **Experimental method** — same workload/seed per policy, scenario matrix, repetitions, software versions, API model/key handling.
7. **Results** — charts for completion time, network monitor usage, deadline satisfaction, CPU/RAM mean utilization sampled during the run, and load; show error bars or per-run variation. Present the global comparison: under the aligned prompt, `ai-global` matches the exhaustive oracle in 18/18 runs and beats greedy on 12/18 (completion 3,080 → 1,539 ms, network 1,466 → 244 units/s, deadline satisfaction 87.2% → 92.9%).
8. **AI audit and overhead** — actual model name, valid decisions (including 72/72 valid global choices), invalid-response errors, provider latency, total decision overhead; show completion metrics with and without overhead; explicitly distinguish live AI from historical fallback runs.
9. **Interpretation and limitations** — where fog placement helps or loses, provider variability, estimate assumptions, monitor units, pending-deadline denominator.
10. **Conclusion and next experiment** — answer the research question only from authenticated live-model runs: the global formulation plus an unambiguous completion-time prompt matches the exhaustive estimate optimum and clearly beats the original greedy/per-task policies. The earlier ambiguous prompt shows the result is prompt-sensitive; propose prompt ablations, more seeds/scenarios, and a dynamic formulation.

Do not present fallback results as proof of LLM benefit. Include the traceability checklist and actual result CSV/chart paths in backup slides.
