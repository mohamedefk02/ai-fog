# AI-Fog DOCX generation handoff

## Instructions for the document-generation AI

Create a polished academic **DOCX** from the report draft in this file. The report draft is in English. Preserve its existing report structure, scope, caveats, technical terminology, and the three separate evidence sets. Improve page layout, heading styles, table readability, captions, page numbering, and a table of contents if appropriate. Keep the report focused on the practical project.

Use the embedded CSV appendices only to verify the draft figures and claims. Do not include the raw CSV appendices in the finished report. Do not invent results, experiments, citations, source references, or methods. Keep these datasets strictly separate: (1) 27 local heuristic-fallback runs; (2) the separate four-decision live Gemini baseline smoke; (3) the 18-run matched live Gemini comparison; and (4) the separate two-run mTLS security smoke test. The fallback data are not Gemini results. The security smoke validates the local secure connection and is not a placement-performance comparison.

**Current-workspace update:** a later global comparison exists in `results/global-comparison-aligned` plus `results/global-comparison-ai` (six scenarios × seeds 42–44; strategies `cloud`, `heuristic`, `ai`, `local-search`, `oracle`, `ai-global`; 72/72 valid global decisions). Under the aligned prompt, `ai-global` matched the exhaustive oracle in 18/18 runs and reduced mean completion from 3,080 ms (greedy) to 1,539 ms. The draft below predates it and still describes only the original per-task policies. Consult `docs/TECHNICAL_REPORT.md` for the current global result and the prompt-sensitivity caveat. Keep the fallback appendix labeled historical.

Keep model terminology consistent with the logged identifier `gemini-decision-1`. Preserve the limitation that placement occurs once per application module/workload class at startup, not dynamically for every incoming tuple. Explain that trust/availability are simulated placement constraints and TLS applies to the local simulator-to-gateway connection, not simulated Fog/Cloud links. Keep CPU/RAM described as time averages only where the dataset supports the 179 one-second samples; do not treat the earlier baseline smoke CSV CPU value as an average. Maintain CSV appendix references in the report as dataset/source notes or convert them to concise footnotes. Return the completed DOCX and, if possible, an editable DOCX with tables/charts; do not return an expanded report that includes this instruction or raw appendix section.

## Report draft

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

The main fallback batch completed 27 runs: three strategies × three seeds × three scenarios (`baseline`, `congested`, `untrusted-b`). The table shows mean and sample standard deviation across three runs. AI rows are the local heuristic fallback because the experiment used `-ForceAiFallback` to disable external calls; they duplicate heuristic placements. These are baseline simulation results and do not demonstrate an LLM advantage. The underlying measurements and per-decision audit are in the [main metrics CSV, Appendix A1], [decision CSV, Appendix A2], and [network-condition CSV, Appendix A3].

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

A separate live Gemini baseline smoke run was completed for `ai / baseline / seed 42`. All four API choices were accepted as valid, with no fallback. The model selected Fog A for the small and deadline-sensitive classes, Fog B for the compute-intensive class, and the cloud for the sensitive-data class; these matched the heuristic choices in the paired baseline run. Measured request latencies were **899.183, 379.804, 402.644, and 413.400 ms**, respectively, with a four-decision mean of **523.758 ms**. The simulated mean tuple completion time was 3,273.562 ms; adding mean decision latency gives the recorded end-to-end estimate of 3,797.319 ms. These values are supported by the separate [baseline decisions CSV, Appendix B1] and [baseline metrics CSV, Appendix B2]. This confirms the live API and response validation path works for this baseline case; it does not establish a general AI advantage and is not part of the 27-run fallback statistics. The archived baseline CSV predates the resource sampler, so its CPU/RAM fields are not used as average-utilization measurements.



A further **matched live comparison** used the same three strategies and seeds 42–44 in `congested` and `untrusted-b` (18 simulation runs; three repetitions per strategy and scenario). Gemini produced 24 valid decisions with no fallback; each selected destination matched the heuristic. Mean completion/deadline/network results therefore match the heuristic:

| Scenario | Strategy | Completion ms | Deadline % | Network units/s | Mean decision ms | End-to-end estimate ms |
|---|---|---:|---:|---:|---:|---:|
| congested | cloud | 7,631.006 | 74.928 | 3,119.616 | 0 | 7,631.006 |
| congested | heuristic | 5,419.255 | 78.762 | 3,023.777 | 0 | 5,419.255 |
| congested | Gemini | 5,419.255 | 78.762 | 3,023.777 | 518.137 | 5,937.393 |
| untrusted-b | cloud | 3,584.452 | 81.458 | 1,194.469 | 0 | 3,584.452 |
| untrusted-b | heuristic | 3,032.294 | 86.435 | 1,145.999 | 0 | 3,032.294 |
| untrusted-b | Gemini | 3,032.294 | 86.435 | 1,145.999 | 537.058 | 3,569.353 |

Across all 24 live Gemini choices, average response time was 527.598 ms. The matched comparison is backed by the [live-comparison metrics CSV, Appendix C1], [decision CSV, Appendix C2], and [network-condition CSV, Appendix C3]. No placement or simulated performance improvement over the heuristic was observed; the API decision overhead increases the estimated end-to-end time. These 18 runs are a separate live-provider experiment, not a continuation of the 27 fallback runs.

## Security and deployment boundary

Simulated policy security still consists of trusted/untrusted eligibility and availability flags for Fog/Cloud placement. In addition, live AI runs now use a separate local decision gateway. The simulator authenticates to it with a client certificate over mutual TLS; the gateway is bound to loopback, checks HTTP method/path/content type, request size and rate, validates a strict JSON schema and node/action allowlists, and rechecks CPU/RAM/deadline/trust/availability using candidate metadata submitted by the authenticated simulator before calling Gemini. The simulator remains the source of truth for simulated node state. The gateway recomputes the completion estimate. Accepted/rejected events are audited without request bodies or secrets. The Gemini API key is held by the gateway process while the simulator is running.

The gateway security tests passed 12 assertions using a fake provider. Separately, two live baseline smoke runs passed eight Gemini decisions through mTLS with no fallback; the [security audit CSV, Appendix D1], [smoke decisions CSV, Appendix D2], and [smoke metrics CSV, Appendix D3] record this separate check. The audit contains eight accepted events, and the decisions CSV records eight valid choices with no fallback. This two-run security-path check is distinct from the one-run baseline Gemini smoke test and the 18-run matched strategy comparison. It validates the secure local integration path only; its metrics are not mixed into either placement comparison. Its CPU/RAM values are 179-sample time averages, but are not used to make comparative claims. The gateway inspects parsed JSON after TLS termination; it is not general packet capture or deep packet inspection. It protects the local simulator-to-gateway connection, not the simulated Fog/Cloud links. Development identities are self-signed certificates stored under ignored `.security/`, with a password in ignored `.env`. The listener is restricted to `127.0.0.1`; no OS firewall rule or remote deployment is configured. A real deployment requires managed identities, rotation/revocation, network firewall policy, and deployment-specific hardening. `scripts/test.ps1` verifies the gateway with a fake provider; those automated tests do not make external AI calls.

## Limitations and next work

- Placement is one application module per workload class at startup, not per-tuple migration or a live changing-state scheduler.
- Capacity is reserved at module placement; modeled task arrivals do not decrement the candidate CPU/RAM state dynamically.
- Fog B's runtime congestion changes network behavior in iFogSim, while the initial placement estimate uses the initial link profile.
- Estimated latency/bandwidth and iFogSim network monitor units are abstractions.
- The live Gemini comparison covered `congested` and `untrusted-b` for seeds 42–44 and found no advantage over the heuristic. Extend it with more matched seeds and, if useful, other network profiles before drawing broader conclusions.
- Eight successful Gemini calls through the mTLS gateway confirm the live path, but two security smoke runs are too few to characterize latency or performance statistically.
- Increase repetitions and include confidence intervals before drawing research-grade conclusions.

## Embedded evidence CSVs

These are included so the report can be converted and checked using this single file. CSV content is quoted verbatim from the project result folders; Appendix IDs match the report references above.

### Appendix A1: Main 27-run fallback batch: metrics.csv

```csv

strategy,scenario,run,seed,completed_tasks,deadline_satisfaction_pct,avg_completion_ms,network_monitor_units_per_s,network_monitor_units_raw,avg_cpu_utilization,avg_ram_utilization,resource_sample_count,cloud_energy,decision_overhead_ms,end_to_end_avg_ms,deferred_tasks,constraint_violations,placed_modules,placed_mips_by_node,fallback_count,simulation_stop_s
"cloud","baseline",1,42,100,85.0000,3084.9278,1195.4169,215175.0400,0.234637,0.036458,179,3.1769,0.0000,3084.9278,0,0,"{cloud:4}","{cloud:2900.0}",0,180.0000
"heuristic","baseline",2,42,85,75.2941,3273.5616,1146.0373,206286.7200,0.640596,0.260417,179,1.8356,0.0000,3273.5616,0,0,"{fog-a:2;fog-b:1;cloud:1}","{fog-a:800.0;fog-b:1500.0;cloud:600.0}",0,180.0000
"ai","baseline",3,42,85,75.2941,3273.5616,1146.0373,206286.7200,0.640596,0.260417,179,1.8356,0.0000,3273.5616,0,0,"{fog-a:2;fog-b:1;cloud:1}","{fog-a:800.0;fog-b:1500.0;cloud:600.0}",4,180.0000
"cloud","baseline",4,43,96,81.2500,3599.3772,1259.9218,226785.9200,0.234637,0.036458,179,3.1937,0.0000,3599.3772,0,0,"{cloud:4}","{cloud:2900.0}",0,180.0000
"heuristic","baseline",5,43,81,88.8889,3016.1346,1212.7040,218286.7200,0.638734,0.260417,179,1.8079,0.0000,3016.1346,0,0,"{fog-a:2;fog-b:1;cloud:1}","{fog-a:800.0;fog-b:1500.0;cloud:600.0}",0,180.0000
"ai","baseline",6,43,81,88.8889,3016.1346,1212.7040,218286.7200,0.638734,0.260417,179,1.8079,0.0000,3016.1346,0,0,"{fog-a:2;fog-b:1;cloud:1}","{fog-a:800.0;fog-b:1500.0;cloud:600.0}",4,180.0000
"cloud","baseline",7,44,96,78.1250,4069.0496,1128.0676,203052.1600,0.234637,0.036458,179,3.1993,0.0000,4069.0496,0,0,"{cloud:4}","{cloud:2900.0}",0,180.0000
"heuristic","baseline",8,44,82,95.1220,2807.1860,1079.2569,194266.2400,0.638734,0.260417,179,1.8289,0.0000,2807.1860,0,0,"{fog-a:2;fog-b:1;cloud:1}","{fog-a:800.0;fog-b:1500.0;cloud:600.0}",0,180.0000
"ai","baseline",9,44,82,95.1220,2807.1860,1079.2569,194266.2400,0.638734,0.260417,179,1.8289,0.0000,2807.1860,0,0,"{fog-a:2;fog-b:1;cloud:1}","{fog-a:800.0;fog-b:1500.0;cloud:600.0}",4,180.0000
"cloud","congested",10,42,89,71.9101,7348.4133,3121.3227,561838.0800,0.234637,0.036458,179,2.8853,0.0000,7348.4133,0,0,"{cloud:4}","{cloud:2900.0}",0,180.0000
"heuristic","congested",11,42,85,68.2353,5641.9236,3023.8151,544286.7200,0.577281,0.260417,179,1.8368,0.0000,5641.9236,0,0,"{fog-a:2;fog-b:1;cloud:1}","{fog-a:800.0;fog-b:1500.0;cloud:600.0}",0,180.0000
"ai","congested",12,42,85,68.2353,5641.9236,3023.8151,544286.7200,0.577281,0.260417,179,1.8368,0.0000,5641.9236,0,0,"{fog-a:2;fog-b:1;cloud:1}","{fog-a:800.0;fog-b:1500.0;cloud:600.0}",4,180.0000
"cloud","congested",13,43,87,73.5632,8019.1751,3316.6578,596998.4000,0.234637,0.036458,179,2.8860,0.0000,8019.1751,0,0,"{cloud:4}","{cloud:2900.0}",0,180.0000
"heuristic","congested",14,43,81,80.2469,5581.2834,3223.8151,580286.7200,0.577281,0.260417,179,1.8091,0.0000,5581.2834,0,0,"{fog-a:2;fog-b:1;cloud:1}","{fog-a:800.0;fog-b:1500.0;cloud:600.0}",0,180.0000
"ai","congested",15,43,81,80.2469,5581.2834,3223.8151,580286.7200,0.577281,0.260417,179,1.8091,0.0000,5581.2834,0,0,"{fog-a:2;fog-b:1;cloud:1}","{fog-a:800.0;fog-b:1500.0;cloud:600.0}",4,180.0000
"cloud","congested",16,44,87,79.3103,7525.4283,2920.8676,525756.1600,0.234637,0.036458,179,2.7739,0.0000,7525.4283,0,0,"{cloud:4}","{cloud:2900.0}",0,180.0000
"heuristic","congested",17,44,82,87.8049,5034.5592,2823.7013,508266.2400,0.575419,0.260417,179,1.8301,0.0000,5034.5592,0,0,"{fog-a:2;fog-b:1;cloud:1}","{fog-a:800.0;fog-b:1500.0;cloud:600.0}",0,180.0000
"ai","congested",18,44,82,87.8049,5034.5592,2823.7013,508266.2400,0.575419,0.260417,179,1.8301,0.0000,5034.5592,0,0,"{fog-a:2;fog-b:1;cloud:1}","{fog-a:800.0;fog-b:1500.0;cloud:600.0}",4,180.0000
"cloud","untrusted-b",19,42,100,85.0000,3084.9278,1195.4169,215175.0400,0.234637,0.036458,179,3.1769,0.0000,3084.9278,0,0,"{cloud:4}","{cloud:2900.0}",0,180.0000
"heuristic","untrusted-b",20,42,85,75.2941,3273.5616,1146.0373,206286.7200,0.640596,0.260417,179,1.8356,0.0000,3273.5616,0,0,"{fog-a:2;fog-b:1;cloud:1}","{fog-a:800.0;fog-b:1500.0;cloud:600.0}",0,180.0000
"ai","untrusted-b",21,42,85,75.2941,3273.5616,1146.0373,206286.7200,0.640596,0.260417,179,1.8356,0.0000,3273.5616,0,0,"{fog-a:2;fog-b:1;cloud:1}","{fog-a:800.0;fog-b:1500.0;cloud:600.0}",4,180.0000
"cloud","untrusted-b",22,43,96,81.2500,3599.3772,1259.9218,226785.9200,0.234637,0.036458,179,3.1937,0.0000,3599.3772,0,0,"{cloud:4}","{cloud:2900.0}",0,180.0000
"heuristic","untrusted-b",23,43,81,88.8889,3016.1346,1212.7040,218286.7200,0.638734,0.260417,179,1.8079,0.0000,3016.1346,0,0,"{fog-a:2;fog-b:1;cloud:1}","{fog-a:800.0;fog-b:1500.0;cloud:600.0}",0,180.0000
"ai","untrusted-b",24,43,81,88.8889,3016.1346,1212.7040,218286.7200,0.638734,0.260417,179,1.8079,0.0000,3016.1346,0,0,"{fog-a:2;fog-b:1;cloud:1}","{fog-a:800.0;fog-b:1500.0;cloud:600.0}",4,180.0000
"cloud","untrusted-b",25,44,96,78.1250,4069.0496,1128.0676,203052.1600,0.234637,0.036458,179,3.1993,0.0000,4069.0496,0,0,"{cloud:4}","{cloud:2900.0}",0,180.0000
"heuristic","untrusted-b",26,44,82,95.1220,2807.1860,1079.2569,194266.2400,0.638734,0.260417,179,1.8289,0.0000,2807.1860,0,0,"{fog-a:2;fog-b:1;cloud:1}","{fog-a:800.0;fog-b:1500.0;cloud:600.0}",0,180.0000
"ai","untrusted-b",27,44,82,95.1220,2807.1860,1079.2569,194266.2400,0.638734,0.260417,179,1.8289,0.0000,2807.1860,0,0,"{fog-a:2;fog-b:1;cloud:1}","{fog-a:800.0;fog-b:1500.0;cloud:600.0}",4,180.0000

```

### Appendix A2: Main 27-run fallback batch: decisions.csv

```csv

strategy,scenario,run,seed,task,valid_actions,selected_node,reason,model,response_ms,response_valid,fallback
"cloud","baseline",1,42,"small","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","baseline",1,42,"compute","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","baseline",1,42,"deadline","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","baseline",1,42,"data","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"heuristic","baseline",2,42,"small","cloud|fog-a|fog-b|defer","fog-a","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","baseline",2,42,"compute","cloud|fog-a|fog-b|defer","fog-b","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","baseline",2,42,"deadline","cloud|fog-a|defer","fog-a","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","baseline",2,42,"data","cloud|fog-a|defer","cloud","lowest estimated completion time","heuristic",0.000,true,false
"ai","baseline",3,42,"small","cloud|fog-a|fog-b|defer","fog-a","AI fallback (local-heuristic): GEMINI_API_KEY is not configured","local-heuristic",0.000,false,true
"ai","baseline",3,42,"compute","cloud|fog-a|fog-b|defer","fog-b","AI fallback (local-heuristic): GEMINI_API_KEY is not configured","local-heuristic",0.000,false,true
"ai","baseline",3,42,"deadline","cloud|fog-a|defer","fog-a","AI fallback (local-heuristic): GEMINI_API_KEY is not configured","local-heuristic",0.000,false,true
"ai","baseline",3,42,"data","cloud|fog-a|defer","cloud","AI fallback (local-heuristic): GEMINI_API_KEY is not configured","local-heuristic",0.000,false,true
"cloud","baseline",4,43,"small","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","baseline",4,43,"compute","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","baseline",4,43,"deadline","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","baseline",4,43,"data","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"heuristic","baseline",5,43,"small","cloud|fog-a|fog-b|defer","fog-a","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","baseline",5,43,"compute","cloud|fog-a|fog-b|defer","fog-b","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","baseline",5,43,"deadline","cloud|fog-a|defer","fog-a","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","baseline",5,43,"data","cloud|fog-a|defer","cloud","lowest estimated completion time","heuristic",0.000,true,false
"ai","baseline",6,43,"small","cloud|fog-a|fog-b|defer","fog-a","AI fallback (local-heuristic): GEMINI_API_KEY is not configured","local-heuristic",0.000,false,true
"ai","baseline",6,43,"compute","cloud|fog-a|fog-b|defer","fog-b","AI fallback (local-heuristic): GEMINI_API_KEY is not configured","local-heuristic",0.000,false,true
"ai","baseline",6,43,"deadline","cloud|fog-a|defer","fog-a","AI fallback (local-heuristic): GEMINI_API_KEY is not configured","local-heuristic",0.000,false,true
"ai","baseline",6,43,"data","cloud|fog-a|defer","cloud","AI fallback (local-heuristic): GEMINI_API_KEY is not configured","local-heuristic",0.000,false,true
"cloud","baseline",7,44,"small","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","baseline",7,44,"compute","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","baseline",7,44,"deadline","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","baseline",7,44,"data","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"heuristic","baseline",8,44,"small","cloud|fog-a|fog-b|defer","fog-a","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","baseline",8,44,"compute","cloud|fog-a|fog-b|defer","fog-b","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","baseline",8,44,"deadline","cloud|fog-a|defer","fog-a","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","baseline",8,44,"data","cloud|fog-a|defer","cloud","lowest estimated completion time","heuristic",0.000,true,false
"ai","baseline",9,44,"small","cloud|fog-a|fog-b|defer","fog-a","AI fallback (local-heuristic): GEMINI_API_KEY is not configured","local-heuristic",0.000,false,true
"ai","baseline",9,44,"compute","cloud|fog-a|fog-b|defer","fog-b","AI fallback (local-heuristic): GEMINI_API_KEY is not configured","local-heuristic",0.000,false,true
"ai","baseline",9,44,"deadline","cloud|fog-a|defer","fog-a","AI fallback (local-heuristic): GEMINI_API_KEY is not configured","local-heuristic",0.000,false,true
"ai","baseline",9,44,"data","cloud|fog-a|defer","cloud","AI fallback (local-heuristic): GEMINI_API_KEY is not configured","local-heuristic",0.000,false,true
"cloud","congested",10,42,"small","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","congested",10,42,"compute","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","congested",10,42,"deadline","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","congested",10,42,"data","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"heuristic","congested",11,42,"small","cloud|fog-a|fog-b|defer","fog-a","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","congested",11,42,"compute","cloud|fog-a|fog-b|defer","fog-b","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","congested",11,42,"deadline","cloud|fog-a|defer","fog-a","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","congested",11,42,"data","cloud|fog-a|defer","cloud","lowest estimated completion time","heuristic",0.000,true,false
"ai","congested",12,42,"small","cloud|fog-a|fog-b|defer","fog-a","AI fallback (local-heuristic): GEMINI_API_KEY is not configured","local-heuristic",0.000,false,true
"ai","congested",12,42,"compute","cloud|fog-a|fog-b|defer","fog-b","AI fallback (local-heuristic): GEMINI_API_KEY is not configured","local-heuristic",0.000,false,true
"ai","congested",12,42,"deadline","cloud|fog-a|defer","fog-a","AI fallback (local-heuristic): GEMINI_API_KEY is not configured","local-heuristic",0.000,false,true
"ai","congested",12,42,"data","cloud|fog-a|defer","cloud","AI fallback (local-heuristic): GEMINI_API_KEY is not configured","local-heuristic",0.000,false,true
"cloud","congested",13,43,"small","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","congested",13,43,"compute","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","congested",13,43,"deadline","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","congested",13,43,"data","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"heuristic","congested",14,43,"small","cloud|fog-a|fog-b|defer","fog-a","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","congested",14,43,"compute","cloud|fog-a|fog-b|defer","fog-b","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","congested",14,43,"deadline","cloud|fog-a|defer","fog-a","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","congested",14,43,"data","cloud|fog-a|defer","cloud","lowest estimated completion time","heuristic",0.000,true,false
"ai","congested",15,43,"small","cloud|fog-a|fog-b|defer","fog-a","AI fallback (local-heuristic): GEMINI_API_KEY is not configured","local-heuristic",0.000,false,true
"ai","congested",15,43,"compute","cloud|fog-a|fog-b|defer","fog-b","AI fallback (local-heuristic): GEMINI_API_KEY is not configured","local-heuristic",0.000,false,true
"ai","congested",15,43,"deadline","cloud|fog-a|defer","fog-a","AI fallback (local-heuristic): GEMINI_API_KEY is not configured","local-heuristic",0.000,false,true
"ai","congested",15,43,"data","cloud|fog-a|defer","cloud","AI fallback (local-heuristic): GEMINI_API_KEY is not configured","local-heuristic",0.000,false,true
"cloud","congested",16,44,"small","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","congested",16,44,"compute","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","congested",16,44,"deadline","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","congested",16,44,"data","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"heuristic","congested",17,44,"small","cloud|fog-a|fog-b|defer","fog-a","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","congested",17,44,"compute","cloud|fog-a|fog-b|defer","fog-b","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","congested",17,44,"deadline","cloud|fog-a|defer","fog-a","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","congested",17,44,"data","cloud|fog-a|defer","cloud","lowest estimated completion time","heuristic",0.000,true,false
"ai","congested",18,44,"small","cloud|fog-a|fog-b|defer","fog-a","AI fallback (local-heuristic): GEMINI_API_KEY is not configured","local-heuristic",0.000,false,true
"ai","congested",18,44,"compute","cloud|fog-a|fog-b|defer","fog-b","AI fallback (local-heuristic): GEMINI_API_KEY is not configured","local-heuristic",0.000,false,true
"ai","congested",18,44,"deadline","cloud|fog-a|defer","fog-a","AI fallback (local-heuristic): GEMINI_API_KEY is not configured","local-heuristic",0.000,false,true
"ai","congested",18,44,"data","cloud|fog-a|defer","cloud","AI fallback (local-heuristic): GEMINI_API_KEY is not configured","local-heuristic",0.000,false,true
"cloud","untrusted-b",19,42,"small","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","untrusted-b",19,42,"compute","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","untrusted-b",19,42,"deadline","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","untrusted-b",19,42,"data","cloud|fog-a|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"heuristic","untrusted-b",20,42,"small","cloud|fog-a|fog-b|defer","fog-a","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","untrusted-b",20,42,"compute","cloud|fog-a|fog-b|defer","fog-b","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","untrusted-b",20,42,"deadline","cloud|fog-a|defer","fog-a","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","untrusted-b",20,42,"data","cloud|fog-a|defer","cloud","lowest estimated completion time","heuristic",0.000,true,false
"ai","untrusted-b",21,42,"small","cloud|fog-a|fog-b|defer","fog-a","AI fallback (local-heuristic): GEMINI_API_KEY is not configured","local-heuristic",0.000,false,true
"ai","untrusted-b",21,42,"compute","cloud|fog-a|fog-b|defer","fog-b","AI fallback (local-heuristic): GEMINI_API_KEY is not configured","local-heuristic",0.000,false,true
"ai","untrusted-b",21,42,"deadline","cloud|fog-a|defer","fog-a","AI fallback (local-heuristic): GEMINI_API_KEY is not configured","local-heuristic",0.000,false,true
"ai","untrusted-b",21,42,"data","cloud|fog-a|defer","cloud","AI fallback (local-heuristic): GEMINI_API_KEY is not configured","local-heuristic",0.000,false,true
"cloud","untrusted-b",22,43,"small","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","untrusted-b",22,43,"compute","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","untrusted-b",22,43,"deadline","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","untrusted-b",22,43,"data","cloud|fog-a|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"heuristic","untrusted-b",23,43,"small","cloud|fog-a|fog-b|defer","fog-a","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","untrusted-b",23,43,"compute","cloud|fog-a|fog-b|defer","fog-b","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","untrusted-b",23,43,"deadline","cloud|fog-a|defer","fog-a","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","untrusted-b",23,43,"data","cloud|fog-a|defer","cloud","lowest estimated completion time","heuristic",0.000,true,false
"ai","untrusted-b",24,43,"small","cloud|fog-a|fog-b|defer","fog-a","AI fallback (local-heuristic): GEMINI_API_KEY is not configured","local-heuristic",0.000,false,true
"ai","untrusted-b",24,43,"compute","cloud|fog-a|fog-b|defer","fog-b","AI fallback (local-heuristic): GEMINI_API_KEY is not configured","local-heuristic",0.000,false,true
"ai","untrusted-b",24,43,"deadline","cloud|fog-a|defer","fog-a","AI fallback (local-heuristic): GEMINI_API_KEY is not configured","local-heuristic",0.000,false,true
"ai","untrusted-b",24,43,"data","cloud|fog-a|defer","cloud","AI fallback (local-heuristic): GEMINI_API_KEY is not configured","local-heuristic",0.000,false,true
"cloud","untrusted-b",25,44,"small","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","untrusted-b",25,44,"compute","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","untrusted-b",25,44,"deadline","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","untrusted-b",25,44,"data","cloud|fog-a|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"heuristic","untrusted-b",26,44,"small","cloud|fog-a|fog-b|defer","fog-a","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","untrusted-b",26,44,"compute","cloud|fog-a|fog-b|defer","fog-b","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","untrusted-b",26,44,"deadline","cloud|fog-a|defer","fog-a","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","untrusted-b",26,44,"data","cloud|fog-a|defer","cloud","lowest estimated completion time","heuristic",0.000,true,false
"ai","untrusted-b",27,44,"small","cloud|fog-a|fog-b|defer","fog-a","AI fallback (local-heuristic): GEMINI_API_KEY is not configured","local-heuristic",0.000,false,true
"ai","untrusted-b",27,44,"compute","cloud|fog-a|fog-b|defer","fog-b","AI fallback (local-heuristic): GEMINI_API_KEY is not configured","local-heuristic",0.000,false,true
"ai","untrusted-b",27,44,"deadline","cloud|fog-a|defer","fog-a","AI fallback (local-heuristic): GEMINI_API_KEY is not configured","local-heuristic",0.000,false,true
"ai","untrusted-b",27,44,"data","cloud|fog-a|defer","cloud","AI fallback (local-heuristic): GEMINI_API_KEY is not configured","local-heuristic",0.000,false,true

```

### Appendix A3: Main 27-run fallback batch: network_conditions.csv

```csv

strategy,scenario,run,simulation_time_s,node,uplink_latency_s,uplink_bandwidth_bytes_s
"cloud","baseline",1,60.000,fog-b,0.250000,12000.00
"cloud","baseline",1,80.000,fog-b,0.060000,60000.00
"heuristic","baseline",2,60.000,fog-b,0.250000,12000.00
"heuristic","baseline",2,80.000,fog-b,0.060000,60000.00
"ai","baseline",3,60.000,fog-b,0.250000,12000.00
"ai","baseline",3,80.000,fog-b,0.060000,60000.00
"cloud","baseline",4,60.000,fog-b,0.250000,12000.00
"cloud","baseline",4,80.000,fog-b,0.060000,60000.00
"heuristic","baseline",5,60.000,fog-b,0.250000,12000.00
"heuristic","baseline",5,80.000,fog-b,0.060000,60000.00
"ai","baseline",6,60.000,fog-b,0.250000,12000.00
"ai","baseline",6,80.000,fog-b,0.060000,60000.00
"cloud","baseline",7,60.000,fog-b,0.250000,12000.00
"cloud","baseline",7,80.000,fog-b,0.060000,60000.00
"heuristic","baseline",8,60.000,fog-b,0.250000,12000.00
"heuristic","baseline",8,80.000,fog-b,0.060000,60000.00
"ai","baseline",9,60.000,fog-b,0.250000,12000.00
"ai","baseline",9,80.000,fog-b,0.060000,60000.00
"cloud","congested",10,60.000,fog-b,0.500000,4000.00
"cloud","congested",10,80.000,fog-b,0.180000,60000.00
"heuristic","congested",11,60.000,fog-b,0.500000,4000.00
"heuristic","congested",11,80.000,fog-b,0.180000,60000.00
"ai","congested",12,60.000,fog-b,0.500000,4000.00
"ai","congested",12,80.000,fog-b,0.180000,60000.00
"cloud","congested",13,60.000,fog-b,0.500000,4000.00
"cloud","congested",13,80.000,fog-b,0.180000,60000.00
"heuristic","congested",14,60.000,fog-b,0.500000,4000.00
"heuristic","congested",14,80.000,fog-b,0.180000,60000.00
"ai","congested",15,60.000,fog-b,0.500000,4000.00
"ai","congested",15,80.000,fog-b,0.180000,60000.00
"cloud","congested",16,60.000,fog-b,0.500000,4000.00
"cloud","congested",16,80.000,fog-b,0.180000,60000.00
"heuristic","congested",17,60.000,fog-b,0.500000,4000.00
"heuristic","congested",17,80.000,fog-b,0.180000,60000.00
"ai","congested",18,60.000,fog-b,0.500000,4000.00
"ai","congested",18,80.000,fog-b,0.180000,60000.00
"cloud","untrusted-b",19,60.000,fog-b,0.250000,12000.00
"cloud","untrusted-b",19,80.000,fog-b,0.060000,60000.00
"heuristic","untrusted-b",20,60.000,fog-b,0.250000,12000.00
"heuristic","untrusted-b",20,80.000,fog-b,0.060000,60000.00
"ai","untrusted-b",21,60.000,fog-b,0.250000,12000.00
"ai","untrusted-b",21,80.000,fog-b,0.060000,60000.00
"cloud","untrusted-b",22,60.000,fog-b,0.250000,12000.00
"cloud","untrusted-b",22,80.000,fog-b,0.060000,60000.00
"heuristic","untrusted-b",23,60.000,fog-b,0.250000,12000.00
"heuristic","untrusted-b",23,80.000,fog-b,0.060000,60000.00
"ai","untrusted-b",24,60.000,fog-b,0.250000,12000.00
"ai","untrusted-b",24,80.000,fog-b,0.060000,60000.00
"cloud","untrusted-b",25,60.000,fog-b,0.250000,12000.00
"cloud","untrusted-b",25,80.000,fog-b,0.060000,60000.00
"heuristic","untrusted-b",26,60.000,fog-b,0.250000,12000.00
"heuristic","untrusted-b",26,80.000,fog-b,0.060000,60000.00
"ai","untrusted-b",27,60.000,fog-b,0.250000,12000.00
"ai","untrusted-b",27,80.000,fog-b,0.060000,60000.00

```

### Appendix B1: Separate live Gemini baseline smoke: decisions.csv

```csv

strategy,scenario,run,seed,task,valid_actions,selected_node,reason,model,response_ms,response_valid,fallback
ai,baseline,1,42,small,cloud|fog-a|fog-b|defer,fog-a,Gemini Decision 1 choice,gemini-decision-1,899.183,True,False
ai,baseline,1,42,compute,cloud|fog-a|fog-b|defer,fog-b,Gemini Decision 1 choice,gemini-decision-1,379.804,True,False
ai,baseline,1,42,deadline,cloud|fog-a|defer,fog-a,Gemini Decision 1 choice,gemini-decision-1,402.644,True,False
ai,baseline,1,42,data,cloud|fog-a|defer,cloud,Gemini Decision 1 choice,gemini-decision-1,413.4,True,False

```

### Appendix B2: Separate live Gemini baseline smoke: metrics.csv

```csv

strategy,scenario,run,seed,completed_tasks,deadline_satisfaction_pct,avg_completion_ms,network_monitor_units_per_s,network_monitor_units_raw,avg_cpu_utilization,avg_ram_utilization,cloud_energy,decision_overhead_ms,end_to_end_avg_ms,deferred_tasks,constraint_violations,placed_modules,placed_mips_by_node,fallback_count,simulation_stop_s
ai,baseline,1,42,85,75.2941,3273.5616,1146.0373,206286.72,1.0,0.260417,1.8356,523.7578,3797.3195,0,0,{fog-a:2;fog-b:1;cloud:1},{fog-a:800.0;fog-b:1500.0;cloud:600.0},0,180.0

```

### Appendix C1: Matched live Gemini comparison: metrics.csv

```csv

strategy,scenario,run,seed,completed_tasks,deadline_satisfaction_pct,avg_completion_ms,network_monitor_units_per_s,network_monitor_units_raw,avg_cpu_utilization,avg_ram_utilization,resource_sample_count,cloud_energy,decision_overhead_ms,end_to_end_avg_ms,deferred_tasks,constraint_violations,placed_modules,placed_mips_by_node,fallback_count,simulation_stop_s
"cloud","congested",1,42,89,71.9101,7348.4133,3121.3227,561838.0800,0.234637,0.036458,179,2.8853,0.0000,7348.4133,0,0,"{cloud:4}","{cloud:2900.0}",0,180.0000
"heuristic","congested",2,42,85,68.2353,5641.9236,3023.8151,544286.7200,0.577281,0.260417,179,1.8368,0.0000,5641.9236,0,0,"{fog-a:2;fog-b:1;cloud:1}","{fog-a:800.0;fog-b:1500.0;cloud:600.0}",0,180.0000
"ai","congested",3,42,85,68.2353,5641.9236,3023.8151,544286.7200,0.577281,0.260417,179,1.8368,540.2419,6182.1655,0,0,"{fog-a:2;fog-b:1;cloud:1}","{fog-a:800.0;fog-b:1500.0;cloud:600.0}",0,180.0000
"cloud","congested",4,43,87,73.5632,8019.1751,3316.6578,596998.4000,0.234637,0.036458,179,2.8860,0.0000,8019.1751,0,0,"{cloud:4}","{cloud:2900.0}",0,180.0000
"heuristic","congested",5,43,81,80.2469,5581.2834,3223.8151,580286.7200,0.577281,0.260417,179,1.8091,0.0000,5581.2834,0,0,"{fog-a:2;fog-b:1;cloud:1}","{fog-a:800.0;fog-b:1500.0;cloud:600.0}",0,180.0000
"ai","congested",6,43,81,80.2469,5581.2834,3223.8151,580286.7200,0.577281,0.260417,179,1.8091,526.3999,6107.6833,0,0,"{fog-a:2;fog-b:1;cloud:1}","{fog-a:800.0;fog-b:1500.0;cloud:600.0}",0,180.0000
"cloud","congested",7,44,87,79.3103,7525.4283,2920.8676,525756.1600,0.234637,0.036458,179,2.7739,0.0000,7525.4283,0,0,"{cloud:4}","{cloud:2900.0}",0,180.0000
"heuristic","congested",8,44,82,87.8049,5034.5592,2823.7013,508266.2400,0.575419,0.260417,179,1.8301,0.0000,5034.5592,0,0,"{fog-a:2;fog-b:1;cloud:1}","{fog-a:800.0;fog-b:1500.0;cloud:600.0}",0,180.0000
"ai","congested",9,44,82,87.8049,5034.5592,2823.7013,508266.2400,0.575419,0.260417,179,1.8301,487.7695,5522.3287,0,0,"{fog-a:2;fog-b:1;cloud:1}","{fog-a:800.0;fog-b:1500.0;cloud:600.0}",0,180.0000
"cloud","untrusted-b",10,42,100,85.0000,3084.9278,1195.4169,215175.0400,0.234637,0.036458,179,3.1769,0.0000,3084.9278,0,0,"{cloud:4}","{cloud:2900.0}",0,180.0000
"heuristic","untrusted-b",11,42,85,75.2941,3273.5616,1146.0373,206286.7200,0.640596,0.260417,179,1.8356,0.0000,3273.5616,0,0,"{fog-a:2;fog-b:1;cloud:1}","{fog-a:800.0;fog-b:1500.0;cloud:600.0}",0,180.0000
"ai","untrusted-b",12,42,85,75.2941,3273.5616,1146.0373,206286.7200,0.640596,0.260417,179,1.8356,487.7355,3761.2971,0,0,"{fog-a:2;fog-b:1;cloud:1}","{fog-a:800.0;fog-b:1500.0;cloud:600.0}",0,180.0000
"cloud","untrusted-b",13,43,96,81.2500,3599.3772,1259.9218,226785.9200,0.234637,0.036458,179,3.1937,0.0000,3599.3772,0,0,"{cloud:4}","{cloud:2900.0}",0,180.0000
"heuristic","untrusted-b",14,43,81,88.8889,3016.1346,1212.7040,218286.7200,0.638734,0.260417,179,1.8079,0.0000,3016.1346,0,0,"{fog-a:2;fog-b:1;cloud:1}","{fog-a:800.0;fog-b:1500.0;cloud:600.0}",0,180.0000
"ai","untrusted-b",15,43,81,88.8889,3016.1346,1212.7040,218286.7200,0.638734,0.260417,179,1.8079,560.5876,3576.7223,0,0,"{fog-a:2;fog-b:1;cloud:1}","{fog-a:800.0;fog-b:1500.0;cloud:600.0}",0,180.0000
"cloud","untrusted-b",16,44,96,78.1250,4069.0496,1128.0676,203052.1600,0.234637,0.036458,179,3.1993,0.0000,4069.0496,0,0,"{cloud:4}","{cloud:2900.0}",0,180.0000
"heuristic","untrusted-b",17,44,82,95.1220,2807.1860,1079.2569,194266.2400,0.638734,0.260417,179,1.8289,0.0000,2807.1860,0,0,"{fog-a:2;fog-b:1;cloud:1}","{fog-a:800.0;fog-b:1500.0;cloud:600.0}",0,180.0000
"ai","untrusted-b",18,44,82,95.1220,2807.1860,1079.2569,194266.2400,0.638734,0.260417,179,1.8289,562.8521,3370.0382,0,0,"{fog-a:2;fog-b:1;cloud:1}","{fog-a:800.0;fog-b:1500.0;cloud:600.0}",0,180.0000

```

### Appendix C2: Matched live Gemini comparison: decisions.csv

```csv

strategy,scenario,run,seed,task,valid_actions,selected_node,reason,model,response_ms,response_valid,fallback
"cloud","congested",1,42,"small","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","congested",1,42,"compute","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","congested",1,42,"deadline","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","congested",1,42,"data","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"heuristic","congested",2,42,"small","cloud|fog-a|fog-b|defer","fog-a","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","congested",2,42,"compute","cloud|fog-a|fog-b|defer","fog-b","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","congested",2,42,"deadline","cloud|fog-a|defer","fog-a","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","congested",2,42,"data","cloud|fog-a|defer","cloud","lowest estimated completion time","heuristic",0.000,true,false
"ai","congested",3,42,"small","cloud|fog-a|fog-b|defer","fog-a","Gemini Decision 1 choice","gemini-decision-1",852.991,true,false
"ai","congested",3,42,"compute","cloud|fog-a|fog-b|defer","fog-b","Gemini Decision 1 choice","gemini-decision-1",546.342,true,false
"ai","congested",3,42,"deadline","cloud|fog-a|defer","fog-a","Gemini Decision 1 choice","gemini-decision-1",377.577,true,false
"ai","congested",3,42,"data","cloud|fog-a|defer","cloud","Gemini Decision 1 choice","gemini-decision-1",384.057,true,false
"cloud","congested",4,43,"small","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","congested",4,43,"compute","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","congested",4,43,"deadline","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","congested",4,43,"data","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"heuristic","congested",5,43,"small","cloud|fog-a|fog-b|defer","fog-a","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","congested",5,43,"compute","cloud|fog-a|fog-b|defer","fog-b","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","congested",5,43,"deadline","cloud|fog-a|defer","fog-a","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","congested",5,43,"data","cloud|fog-a|defer","cloud","lowest estimated completion time","heuristic",0.000,true,false
"ai","congested",6,43,"small","cloud|fog-a|fog-b|defer","fog-a","Gemini Decision 1 choice","gemini-decision-1",904.764,true,false
"ai","congested",6,43,"compute","cloud|fog-a|fog-b|defer","fog-b","Gemini Decision 1 choice","gemini-decision-1",426.228,true,false
"ai","congested",6,43,"deadline","cloud|fog-a|defer","fog-a","Gemini Decision 1 choice","gemini-decision-1",389.057,true,false
"ai","congested",6,43,"data","cloud|fog-a|defer","cloud","Gemini Decision 1 choice","gemini-decision-1",385.550,true,false
"cloud","congested",7,44,"small","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","congested",7,44,"compute","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","congested",7,44,"deadline","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","congested",7,44,"data","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"heuristic","congested",8,44,"small","cloud|fog-a|fog-b|defer","fog-a","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","congested",8,44,"compute","cloud|fog-a|fog-b|defer","fog-b","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","congested",8,44,"deadline","cloud|fog-a|defer","fog-a","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","congested",8,44,"data","cloud|fog-a|defer","cloud","lowest estimated completion time","heuristic",0.000,true,false
"ai","congested",9,44,"small","cloud|fog-a|fog-b|defer","fog-a","Gemini Decision 1 choice","gemini-decision-1",768.309,true,false
"ai","congested",9,44,"compute","cloud|fog-a|fog-b|defer","fog-b","Gemini Decision 1 choice","gemini-decision-1",395.232,true,false
"ai","congested",9,44,"deadline","cloud|fog-a|defer","fog-a","Gemini Decision 1 choice","gemini-decision-1",418.844,true,false
"ai","congested",9,44,"data","cloud|fog-a|defer","cloud","Gemini Decision 1 choice","gemini-decision-1",368.694,true,false
"cloud","untrusted-b",10,42,"small","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","untrusted-b",10,42,"compute","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","untrusted-b",10,42,"deadline","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","untrusted-b",10,42,"data","cloud|fog-a|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"heuristic","untrusted-b",11,42,"small","cloud|fog-a|fog-b|defer","fog-a","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","untrusted-b",11,42,"compute","cloud|fog-a|fog-b|defer","fog-b","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","untrusted-b",11,42,"deadline","cloud|fog-a|defer","fog-a","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","untrusted-b",11,42,"data","cloud|fog-a|defer","cloud","lowest estimated completion time","heuristic",0.000,true,false
"ai","untrusted-b",12,42,"small","cloud|fog-a|fog-b|defer","fog-a","Gemini Decision 1 choice","gemini-decision-1",824.506,true,false
"ai","untrusted-b",12,42,"compute","cloud|fog-a|fog-b|defer","fog-b","Gemini Decision 1 choice","gemini-decision-1",371.427,true,false
"ai","untrusted-b",12,42,"deadline","cloud|fog-a|defer","fog-a","Gemini Decision 1 choice","gemini-decision-1",373.509,true,false
"ai","untrusted-b",12,42,"data","cloud|fog-a|defer","cloud","Gemini Decision 1 choice","gemini-decision-1",381.501,true,false
"cloud","untrusted-b",13,43,"small","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","untrusted-b",13,43,"compute","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","untrusted-b",13,43,"deadline","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","untrusted-b",13,43,"data","cloud|fog-a|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"heuristic","untrusted-b",14,43,"small","cloud|fog-a|fog-b|defer","fog-a","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","untrusted-b",14,43,"compute","cloud|fog-a|fog-b|defer","fog-b","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","untrusted-b",14,43,"deadline","cloud|fog-a|defer","fog-a","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","untrusted-b",14,43,"data","cloud|fog-a|defer","cloud","lowest estimated completion time","heuristic",0.000,true,false
"ai","untrusted-b",15,43,"small","cloud|fog-a|fog-b|defer","fog-a","Gemini Decision 1 choice","gemini-decision-1",933.276,true,false
"ai","untrusted-b",15,43,"compute","cloud|fog-a|fog-b|defer","fog-b","Gemini Decision 1 choice","gemini-decision-1",430.426,true,false
"ai","untrusted-b",15,43,"deadline","cloud|fog-a|defer","fog-a","Gemini Decision 1 choice","gemini-decision-1",407.888,true,false
"ai","untrusted-b",15,43,"data","cloud|fog-a|defer","cloud","Gemini Decision 1 choice","gemini-decision-1",470.760,true,false
"cloud","untrusted-b",16,44,"small","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","untrusted-b",16,44,"compute","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","untrusted-b",16,44,"deadline","cloud|fog-a|fog-b|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"cloud","untrusted-b",16,44,"data","cloud|fog-a|defer","cloud","Cloud-only baseline","cloud-only",0.000,true,false
"heuristic","untrusted-b",17,44,"small","cloud|fog-a|fog-b|defer","fog-a","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","untrusted-b",17,44,"compute","cloud|fog-a|fog-b|defer","fog-b","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","untrusted-b",17,44,"deadline","cloud|fog-a|defer","fog-a","lowest estimated completion time","heuristic",0.000,true,false
"heuristic","untrusted-b",17,44,"data","cloud|fog-a|defer","cloud","lowest estimated completion time","heuristic",0.000,true,false
"ai","untrusted-b",18,44,"small","cloud|fog-a|fog-b|defer","fog-a","Gemini Decision 1 choice","gemini-decision-1",1049.398,true,false
"ai","untrusted-b",18,44,"compute","cloud|fog-a|fog-b|defer","fog-b","Gemini Decision 1 choice","gemini-decision-1",430.512,true,false
"ai","untrusted-b",18,44,"deadline","cloud|fog-a|defer","fog-a","Gemini Decision 1 choice","gemini-decision-1",380.255,true,false
"ai","untrusted-b",18,44,"data","cloud|fog-a|defer","cloud","Gemini Decision 1 choice","gemini-decision-1",391.243,true,false

```

### Appendix C3: Matched live Gemini comparison: network_conditions.csv

```csv

strategy,scenario,run,simulation_time_s,node,uplink_latency_s,uplink_bandwidth_bytes_s
"cloud","congested",1,60.000,fog-b,0.500000,4000.00
"cloud","congested",1,80.000,fog-b,0.180000,60000.00
"heuristic","congested",2,60.000,fog-b,0.500000,4000.00
"heuristic","congested",2,80.000,fog-b,0.180000,60000.00
"ai","congested",3,60.000,fog-b,0.500000,4000.00
"ai","congested",3,80.000,fog-b,0.180000,60000.00
"cloud","congested",4,60.000,fog-b,0.500000,4000.00
"cloud","congested",4,80.000,fog-b,0.180000,60000.00
"heuristic","congested",5,60.000,fog-b,0.500000,4000.00
"heuristic","congested",5,80.000,fog-b,0.180000,60000.00
"ai","congested",6,60.000,fog-b,0.500000,4000.00
"ai","congested",6,80.000,fog-b,0.180000,60000.00
"cloud","congested",7,60.000,fog-b,0.500000,4000.00
"cloud","congested",7,80.000,fog-b,0.180000,60000.00
"heuristic","congested",8,60.000,fog-b,0.500000,4000.00
"heuristic","congested",8,80.000,fog-b,0.180000,60000.00
"ai","congested",9,60.000,fog-b,0.500000,4000.00
"ai","congested",9,80.000,fog-b,0.180000,60000.00
"cloud","untrusted-b",10,60.000,fog-b,0.250000,12000.00
"cloud","untrusted-b",10,80.000,fog-b,0.060000,60000.00
"heuristic","untrusted-b",11,60.000,fog-b,0.250000,12000.00
"heuristic","untrusted-b",11,80.000,fog-b,0.060000,60000.00
"ai","untrusted-b",12,60.000,fog-b,0.250000,12000.00
"ai","untrusted-b",12,80.000,fog-b,0.060000,60000.00
"cloud","untrusted-b",13,60.000,fog-b,0.250000,12000.00
"cloud","untrusted-b",13,80.000,fog-b,0.060000,60000.00
"heuristic","untrusted-b",14,60.000,fog-b,0.250000,12000.00
"heuristic","untrusted-b",14,80.000,fog-b,0.060000,60000.00
"ai","untrusted-b",15,60.000,fog-b,0.250000,12000.00
"ai","untrusted-b",15,80.000,fog-b,0.060000,60000.00
"cloud","untrusted-b",16,60.000,fog-b,0.250000,12000.00
"cloud","untrusted-b",16,80.000,fog-b,0.060000,60000.00
"heuristic","untrusted-b",17,60.000,fog-b,0.250000,12000.00
"heuristic","untrusted-b",17,80.000,fog-b,0.060000,60000.00
"ai","untrusted-b",18,60.000,fog-b,0.250000,12000.00
"ai","untrusted-b",18,80.000,fog-b,0.060000,60000.00

```

### Appendix D1: Separate mTLS security smoke: security-audit.csv

```csv

timestamp,event,detail,peer,remote_address
2026-12-14T23:24:47.518278200Z,accepted,decision_processed,CN=AI-Fog Simulator Client,127.0.0.1
2026-12-14T23:24:48.013068200Z,accepted,decision_processed,CN=AI-Fog Simulator Client,127.0.0.1
2026-12-14T23:24:48.372293Z,accepted,decision_processed,CN=AI-Fog Simulator Client,127.0.0.1
2026-12-14T23:24:48.751134500Z,accepted,decision_processed,CN=AI-Fog Simulator Client,127.0.0.1
2026-12-14T23:26:51.982069300Z,accepted,decision_processed,CN=AI-Fog Simulator Client,127.0.0.1
2026-12-14T23:26:54.250881800Z,accepted,decision_processed,CN=AI-Fog Simulator Client,127.0.0.1
2026-12-14T23:26:54.906692700Z,accepted,decision_processed,CN=AI-Fog Simulator Client,127.0.0.1
2026-12-14T23:26:55.322256100Z,accepted,decision_processed,CN=AI-Fog Simulator Client,127.0.0.1

```

### Appendix D2: Separate mTLS security smoke: decisions.csv

```csv

strategy,scenario,run,seed,task,valid_actions,selected_node,reason,model,response_ms,response_valid,fallback
"ai","baseline",1,42,"small","cloud|fog-a|fog-b|defer","fog-a","Gemini Decision 1 choice","gemini-decision-1",1967.375,true,false
"ai","baseline",1,42,"compute","cloud|fog-a|fog-b|defer","fog-b","Gemini Decision 1 choice","gemini-decision-1",444.023,true,false
"ai","baseline",1,42,"deadline","cloud|fog-a|defer","fog-a","Gemini Decision 1 choice","gemini-decision-1",358.785,true,false
"ai","baseline",1,42,"data","cloud|fog-a|defer","cloud","Gemini Decision 1 choice","gemini-decision-1",378.450,true,false
"ai","baseline",2,42,"small","cloud|fog-a|fog-b|defer","fog-a","Gemini Decision 1 choice","gemini-decision-1",2470.164,true,false
"ai","baseline",2,42,"compute","cloud|fog-a|fog-b|defer","fog-b","Gemini Decision 1 choice","gemini-decision-1",2213.805,true,false
"ai","baseline",2,42,"deadline","cloud|fog-a|defer","fog-a","Gemini Decision 1 choice","gemini-decision-1",654.021,true,false
"ai","baseline",2,42,"data","cloud|fog-a|defer","cloud","Gemini Decision 1 choice","gemini-decision-1",415.267,true,false

```

### Appendix D3: Separate mTLS security smoke: metrics.csv

```csv

strategy,scenario,run,seed,completed_tasks,deadline_satisfaction_pct,avg_completion_ms,network_monitor_units_per_s,network_monitor_units_raw,avg_cpu_utilization,avg_ram_utilization,resource_sample_count,cloud_energy,decision_overhead_ms,end_to_end_avg_ms,deferred_tasks,constraint_violations,placed_modules,placed_mips_by_node,fallback_count,simulation_stop_s
"ai","baseline",1,42,85,75.2941,3273.5616,1146.0373,206286.7200,0.640596,0.260417,179,1.8356,787.1580,4060.7196,0,0,"{fog-a:2;fog-b:1;cloud:1}","{fog-a:800.0;fog-b:1500.0;cloud:600.0}",0,180.0000
"ai","baseline",2,42,85,75.2941,3273.5616,1146.0373,206286.7200,0.640596,0.260417,179,1.8356,1438.3142,4711.8758,0,0,"{fog-a:2;fog-b:1;cloud:1}","{fog-a:800.0;fog-b:1500.0;cloud:600.0}",0,180.0000

```
