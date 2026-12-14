# Final presentation outline

1. **Problem and research question** — task placement across nearby fog, second fog, and cloud; deadline, resource, and trust tradeoffs.
2. **System architecture** — show the README Mermaid diagram; identify Student 1's simulation work and Student 2's decision/evaluation work.
3. **Simulator and workload** — iFogSim2 version/source, topology, node resources, task classes, arrivals, deadlines, sensitive task.
4. **Placement policies** — cloud-only, minimum estimated completion heuristic, and bounded-choice AI with independent constraint filtering.
5. **Network and security scenarios** — latency/bandwidth changes; simulated Fog/Cloud trust eligibility; real local mTLS between simulator and decision gateway; request filtering after TLS; limits (no Fog/Cloud TLS, OS firewall rule, or packet capture).
6. **Experimental method** — same workload/seed per policy, scenario matrix, repetitions, software versions, API model/key handling.
7. **Results** — charts for completion time, network monitor usage, deadline satisfaction, CPU/RAM mean utilization sampled during the run, and load; show error bars or per-run variation.
8. **AI audit and overhead** — actual model name, valid decisions, fallback frequency, provider latency, total decision overhead; explicitly distinguish live AI from fallback runs.
9. **Interpretation and limitations** — where fog placement helps or loses, provider variability, estimate assumptions, monitor units, pending-deadline denominator.
10. **Conclusion and next experiment** — answer the research question only from authenticated live-model runs; propose additional seeds/scenarios.

Do not present fallback results as proof of LLM benefit. Include the traceability checklist and actual result CSV/chart paths in backup slides.
