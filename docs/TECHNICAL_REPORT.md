# AI-Fog technical report

## Research question

Can an orchestration decision based on task demand, available device resources, network conditions, deadlines, and trust select a useful execution location in a small Fog/Cloud simulation? The comparison uses the same iFogSim2 topology and hard eligibility rules for cloud-only, deterministic heuristic, and AI-assisted placement.

## Simulator and topology

The source is vendored from [Cloudslab/iFogSim](https://github.com/Cloudslab/iFogSim). A FogBroker submits one application to the standard iFogSim2 Controller. A custom `ModulePlacement` subclass maps application modules to one cloud datacenter and two fog devices. Two sensor sources generate workload tuple classes from the fog nodes; actuator delivery marks task completion.

| Device | CPU (MIPS) | RAM (MB) | Base uplink | Scenario role |
|---|---:|---:|---:|---|
| Fog A | 2,500 | 2,048 | 100,000 B/s; 20 ms to cloud | Nearby low-latency fog |
| Fog B | 1,800 | 1,536 | 60,000 B/s; 60 ms to cloud | Different latency/capacity; congestion profile |
| Cloud | 12,000 | 16,384 | 1,000,000 B/s | High capacity and remote execution |

The `scarce` profile lowers fog CPU/RAM. `fog-a-down` and `untrusted-b` make the named candidate ineligible in the constraint layer. `high-latency` scales base uplink latency. `congested` changes Fog B latency/bandwidth at simulation seconds 60 and 80. The `high-load` scenario increases sensor arrival frequency. The environment does not contain packet queueing, transport retransmission, or device failures; availability/trust are modeled as eligibility attributes.

## Workload and policies

Four repeating sensor flows represent small, compute-heavy, tight-deadline, and sensitive-data work. Their tuple sizes, CPU lengths, module MIPS, RAM, deadlines, source node, and trust requirements are explicit in `TaskProfile`. Seeded arrival jitter applies the same arrival schedule to all strategies in one run.

1. **Cloud-only:** choose cloud if feasible under the shared constraints; otherwise defer.
2. **Heuristic:** choose the feasible candidate with minimum estimated completion time.
3. **AI-assisted:** send the filtered task/candidate/action state to a bounded-choice provider; accept only an eligible action. Invalid responses and timeouts fall back to the same heuristic.

Hard filters exclude unavailable nodes, untrusted nodes for sensitive tasks, insufficient CPU/RAM, and estimates that miss the deadline. If nothing remains, the task is deferred. These checks execute outside the model adapter.

The estimate uses `latency + (data_bytes / bandwidth_bytes_per_second) + (tuple_cpu_length / configured_module_mips)` converted to milliseconds. This is a selection feature and an approximation; actual simulated completion time is measured independently from sensor emission to actuator delivery.

## AI service and reproducibility

The provider-neutral `DecisionEngine` boundary currently has a Google Gemini Decision 1 implementation. It requests a `choice` answer from Google's Decisions API and checks the answer against the exact valid-action list. Credentials are read from `GEMINI_API_KEY`; they are not stored in source or CSV output. See Google's [API documentation](https://aistudio.google.com/docs/decisions-api). Jev was investigated using its public [API docs](https://jev-ai.org/docs/); the project does not claim an affiliation and has no Jev adapter.

The 27-run comparison batch was executed without `GEMINI_API_KEY`, so its `ai` rows exercised the missing-credential fallback. Those rows are useful for testing safety and reproducibility but are not an LLM performance result.

## Measures and analysis

`metrics.csv` contains completion count and latency, deadline satisfaction, iFogSim network monitor usage, stop-time host CPU/RAM samples, cloud energy, decision overhead, end-to-end latency estimate, deferrals, eligibility violations, module placement, and fallback count. `decisions.csv` captures allowed actions and AI audit details. `network_conditions.csv` records profile changes.

The iFogSim network monitor reports latency × tuple-size units; its output is not literal wire bytes. CPU/RAM are snapshots at simulation stop, not temporal averages. Completion counts are repeated workload tuple instances rather than unique module types. Deadline satisfaction uses completed instances only, so pending tasks are not counted as misses; this limitation should be considered when interpreting the percentage.

Run `scripts/run-experiments.ps1` for three strategies × three scenarios × three fixed seeds and then `python evaluation/analyze.py`. The script computes per-scenario strategy summaries and emits charts. Extend scenario/seed parameters for a stronger study. Do not edit measured CSVs manually.

## Current results

The default batch completed 27 runs: three strategies × three seeds × three scenarios (`baseline`, `congested`, `untrusted-b`). The table shows mean and sample standard deviation across three runs. AI rows are the local heuristic fallback because no provider credential was configured; they duplicate heuristic placements. These are baseline simulation results and do not demonstrate an LLM advantage.

| Scenario | Strategy | Completion ms, mean ± SD | Deadline satisfaction %, mean ± SD | Network monitor units/s, mean |
|---|---|---:|---:|---:|
| baseline | cloud | 3,584 ± 492 | 81.46 ± 3.44 | 1,194.47 |
| baseline | heuristic | 3,032 ± 234 | 86.44 ± 10.14 | 1,146.00 |
| baseline | AI fallback | 3,032 ± 234 | 86.44 ± 10.14 | 1,146.00 |
| congested | cloud | 7,631 ± 348 | 74.93 ± 3.88 | 3,119.62 |
| congested | heuristic | 5,419 ± 335 | 78.76 ± 9.87 | 3,023.78 |
| congested | AI fallback | 5,419 ± 335 | 78.76 ± 9.87 | 3,023.78 |
| untrusted-b | cloud | 3,584 ± 492 | 81.46 ± 3.44 | 1,194.47 |
| untrusted-b | heuristic | 3,032 ± 234 | 86.44 ± 10.14 | 1,146.00 |
| untrusted-b | AI fallback | 3,032 ± 234 | 86.44 ± 10.14 | 1,146.00 |

The heuristic improves these workload outcomes over cloud-only in the tested cases, while the fallback behaves identically by design. Each `ai` run recorded four fallbacks, one for each workload class. In the untrusted scenario the sensitive data flow's valid actions omit Fog B; in the no-feasible validation all four tasks explicitly defer. Results and charts are under `results/experiment` and `results/experiment/analysis`; the no-feasible smoke check is under `results/validation`.

A separate live Gemini smoke run was then completed for `ai / baseline / seed 42`. All four API choices were accepted as valid, with no fallback. Gemini selected Fog A for the small and deadline-sensitive classes, Fog B for the compute-intensive class, and the cloud for the sensitive-data class; these matched the heuristic choices in the paired baseline run. Measured request latencies were **899.183, 379.804, 402.644, and 413.400 ms**, respectively, with a four-decision mean of **523.758 ms**. The simulated mean tuple completion time was 3,273.562 ms; adding mean decision latency gives the recorded end-to-end estimate of 3,797.319 ms. This confirms the live API and response validation path works. It is one run with four workload-class decisions and does not establish an average AI advantage.

## Security and deployment boundary

Simulated policy security consists of trusted/untrusted eligibility and availability flags; a sensitive task may only choose trusted candidates. This proves that model output cannot override those filters. It does not simulate actual TLS, firewalls, packet inspection, or attacks. A real orchestrator should use authenticated TLS (mutual TLS between services where practical), scoped/rotated secrets, authorization on the placement API, and server-side provider credentials. The simulator is not a security testbed.

## Limitations and next work

- Placement is one application module per workload class at startup, not per-tuple migration or a live changing-state scheduler.
- Capacity is reserved at module placement; modeled task arrivals do not decrement the candidate CPU/RAM state dynamically.
- Fog B's runtime congestion changes network behavior in iFogSim, while the initial placement estimate uses the initial link profile.
- Estimated latency/bandwidth and iFogSim network monitor units are abstractions.
- A valid external provider key and account are required to evaluate LLM decisions and measure real API latency.
- Increase repetitions and include confidence intervals before drawing research-grade conclusions.
