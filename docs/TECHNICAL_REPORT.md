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

The provider-neutral `DecisionEngine` boundary currently has a Google Gemini API adapter. The live runs recorded the model identifier `gemini-decision-1`; the adapter requests a `choice` answer from Google's Decisions API and checks it against the exact valid-action list. The gateway reads `GEMINI_API_KEY`; the simulator process does not receive the key during a secure run, and it is not written to source or CSV output. See Google's [API documentation](https://aistudio.google.com/docs/decisions-api). Jev was investigated using its public [API docs](https://jev-ai.org/docs/); the project does not claim an affiliation and has no Jev adapter.

The main 27-run comparison batch used a controlled local heuristic fallback for every AI decision. Those rows verify fallback behavior and reproducibility but are not an LLM performance result. A separate live batch compares cloud-only, heuristic, and Gemini for three seeds in both `congested` and `untrusted-b`. The fallback batch and live Gemini batch are separate datasets and must not be combined into one statistical result.

## Measures and analysis

`metrics.csv` contains completion count and latency, deadline satisfaction, iFogSim network monitor usage, host CPU/RAM time averages from one-second samples, cloud energy, decision overhead, end-to-end latency estimate, deferrals, eligibility violations, module placement, and fallback count. `decisions.csv` captures allowed actions and AI audit details. `network_conditions.csv` records profile changes.

The iFogSim network monitor reports latency × tuple-size units; its output is not literal wire bytes. CPU/RAM are means of 1-second host samples over the simulated run (179 samples per run), not stop-time snapshots. Completion counts are repeated workload tuple instances rather than unique module types. Deadline satisfaction uses completed instances only, so pending tasks are not counted as misses; this limitation should be considered when interpreting the percentage.

Run `scripts/run-experiments.ps1` for three strategies × three scenarios × three fixed seeds and then `python evaluation/analyze.py`. The script computes per-scenario strategy summaries and emits charts. Extend scenario/seed parameters for a stronger study. Do not edit measured CSVs manually.

## Current results

The main fallback batch completed 27 runs: three strategies × three seeds × three scenarios (`baseline`, `congested`, `untrusted-b`). The table shows mean and sample standard deviation across three runs. AI rows are the local heuristic fallback because the experiment used `-ForceAiFallback` to disable external calls; they duplicate heuristic placements. These are baseline simulation results and do not demonstrate an LLM advantage. The underlying measurements and per-decision audit are in the [main metrics CSV](../results/final-statistical-comparison/metrics.csv), [decision CSV](../results/final-statistical-comparison/decisions.csv), and [network-condition CSV](../results/final-statistical-comparison/network_conditions.csv).

| Scenario | Strategy | Completion ms, mean ± SD | Deadline satisfaction %, mean ± SD | Network monitor units/s, mean | Mean CPU % | Mean RAM % |
|---|---|---:|---:|---:|---:|---:|
| baseline | cloud | 3,584 ± 492 | 81.46 ± 3.44 | 1,194.47 | 23.46 | 3.65 |
| baseline | heuristic | 3,032 ± 234 | 86.44 ± 10.14 | 1,146.00 | 63.94 | 26.04 |
| baseline | AI fallback | 3,032 ± 234 | 86.44 ± 10.14 | 1,146.00 | 63.94 | 26.04 |
| congested | cloud | 7,631 ± 348 | 74.93 ± 3.88 | 3,119.62 | 23.46 | 3.65 |
| congested | heuristic | 5,419 ± 335 | 78.76 ± 9.87 | 3,023.78 | 57.67 | 26.04 |
| congested | AI fallback | 5,419 ± 335 | 78.76 ± 9.87 | 3,023.78 | 57.67 | 26.04 |
| untrusted-b | cloud | 3,584 ± 492 | 81.46 ± 3.44 | 1,194.47 | 23.46 | 3.65 |
| untrusted-b | heuristic | 3,032 ± 234 | 86.44 ± 10.14 | 1,146.00 | 63.94 | 26.04 |
| untrusted-b | AI fallback | 3,032 ± 234 | 86.44 ± 10.14 | 1,146.00 | 63.94 | 26.04 |

The recorded static module placement was `{cloud:4}` for cloud-only and `{fog-a:2;fog-b:1;cloud:1}` for heuristic and AI fallback. These are workload-class module counts at startup, not counts of all tuple instances or a dynamic load-balancing measure. The heuristic improves these workload outcomes over cloud-only in the tested cases, while the fallback behaves identically by design. Each `ai` run recorded four fallbacks, one for each workload class (36 fallback decisions total across the nine AI runs). In the untrusted scenario the sensitive data flow's valid actions omit Fog B; in the no-feasible validation all four tasks explicitly defer. The charts are in `results/final-statistical-comparison/analysis`; the no-feasible check is under `results/validation`. CPU/RAM figures in the table are mean host utilization over the run, based on 179 one-second samples per simulation; they are not final snapshots.

A separate live Gemini baseline smoke run was completed for `ai / baseline / seed 42`. All four API choices were accepted as valid, with no fallback. The model selected Fog A for the small and deadline-sensitive classes, Fog B for the compute-intensive class, and the cloud for the sensitive-data class; these matched the heuristic choices in the paired baseline run. Measured request latencies were **899.183, 379.804, 402.644, and 413.400 ms**, respectively, with a four-decision mean of **523.758 ms**. The simulated mean tuple completion time was 3,273.562 ms; adding mean decision latency gives the recorded end-to-end estimate of 3,797.319 ms. These values are supported by the separate [baseline decisions CSV](../results/live-gemini-baseline/decisions.csv) and [baseline metrics CSV](../results/live-gemini-baseline/metrics.csv). This confirms the live API and response validation path works for this baseline case; it does not establish a general AI advantage and is not part of the 27-run fallback statistics. The archived baseline CSV predates the resource sampler, so its CPU/RAM fields are not used as average-utilization measurements.



A further **matched live comparison** used the same three strategies and seeds 42–44 in `congested` and `untrusted-b` (18 simulation runs; three repetitions per strategy and scenario). Gemini produced 24 valid decisions with no fallback; each selected destination matched the heuristic. Mean completion/deadline/network results therefore match the heuristic:

| Scenario | Strategy | Completion ms | Deadline % | Network units/s | Mean decision ms | End-to-end estimate ms |
|---|---|---:|---:|---:|---:|---:|
| congested | cloud | 7,631.006 | 74.928 | 3,119.616 | 0 | 7,631.006 |
| congested | heuristic | 5,419.255 | 78.762 | 3,023.777 | 0 | 5,419.255 |
| congested | Gemini | 5,419.255 | 78.762 | 3,023.777 | 518.137 | 5,937.393 |
| untrusted-b | cloud | 3,584.452 | 81.458 | 1,194.469 | 0 | 3,584.452 |
| untrusted-b | heuristic | 3,032.294 | 86.435 | 1,145.999 | 0 | 3,032.294 |
| untrusted-b | Gemini | 3,032.294 | 86.435 | 1,145.999 | 537.058 | 3,569.353 |

Across all 24 live Gemini choices, average response time was 527.598 ms. The matched comparison is backed by the [live-comparison metrics CSV](../results/live-ai-final/metrics.csv), [decision CSV](../results/live-ai-final/decisions.csv), and [network-condition CSV](../results/live-ai-final/network_conditions.csv). No placement or simulated performance improvement over the heuristic was observed; the API decision overhead increases the estimated end-to-end time. These 18 runs are a separate live-provider experiment, not a continuation of the 27 fallback runs.

## Security and deployment boundary

Simulated policy security still consists of trusted/untrusted eligibility and availability flags for Fog/Cloud placement. In addition, live AI runs now use a separate local decision gateway. The simulator authenticates to it with a client certificate over mutual TLS; the gateway is bound to loopback, checks HTTP method/path/content type, request size and rate, validates a strict JSON schema and node/action allowlists, and rechecks CPU/RAM/deadline/trust/availability using candidate metadata submitted by the authenticated simulator before calling Gemini. The simulator remains the source of truth for simulated node state. The gateway recomputes the completion estimate. Accepted/rejected events are audited without request bodies or secrets. The Gemini API key is held by the gateway process while the simulator is running.

The gateway security tests passed 12 assertions using a fake provider. Separately, two live baseline smoke runs passed eight Gemini decisions through mTLS with no fallback; the [security audit CSV](../results/security-gateway-live-smoke-final/security-audit.csv), [smoke decisions CSV](../results/security-gateway-live-smoke-final/decisions.csv), and [smoke metrics CSV](../results/security-gateway-live-smoke-final/metrics.csv) record this separate check. The audit contains eight accepted events, and the decisions CSV records eight valid choices with no fallback. This two-run security-path check is distinct from the one-run baseline Gemini smoke test and the 18-run matched strategy comparison. It validates the secure local integration path only; its metrics are not mixed into either placement comparison. Its CPU/RAM values are 179-sample time averages, but are not used to make comparative claims. The gateway inspects parsed JSON after TLS termination; it is not general packet capture or deep packet inspection. It protects the local simulator-to-gateway connection, not the simulated Fog/Cloud links. Development identities are self-signed certificates stored under ignored `.security/`, with a password in ignored `.env`. The listener is restricted to `127.0.0.1`; no OS firewall rule or remote deployment is configured. A real deployment requires managed identities, rotation/revocation, network firewall policy, and deployment-specific hardening. `scripts/test.ps1` verifies the gateway with a fake provider; those automated tests do not make external AI calls.

## Limitations and next work

- Placement is one application module per workload class at startup, not per-tuple migration or a live changing-state scheduler.
- Capacity is reserved at module placement; modeled task arrivals do not decrement the candidate CPU/RAM state dynamically.
- Fog B's runtime congestion changes network behavior in iFogSim, while the initial placement estimate uses the initial link profile.
- Estimated latency/bandwidth and iFogSim network monitor units are abstractions.
- The live Gemini comparison covered `congested` and `untrusted-b` for seeds 42–44 and found no advantage over the heuristic. Extend it with more matched seeds and, if useful, other network profiles before drawing broader conclusions.
- Eight successful Gemini calls through the mTLS gateway confirm the live path, but two security smoke runs are too few to characterize latency or performance statistically.
- Increase repetitions and include confidence intervals before drawing research-grade conclusions.
