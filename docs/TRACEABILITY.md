# Requirements traceability

Status definitions: **Implemented and tested** means demonstrated by a build/runtime check in this workspace; **Partially implemented** means code exists but a required real-provider or breadth check is pending; **Not implemented** includes the reason.

| Requirement | Status | Evidence / limit |
|---|---|---|
| Official iFogSim2 source inspected; existing example runs | Implemented and tested | Upstream README/source inspected; upstream VRGameFog example ran on JDK 21. Vendored upstream files in `vendor/iFogSim2`. |
| Java simulator with one cloud and two fog nodes | Implemented and tested | `AiFogSimulation` builds topology; smoke run completed to 180 simulated seconds. |
| IoT workloads, varied CPU/data/deadlines | Implemented and tested | Four recurring task profiles in `TaskProfile`; tasks reached modules and actuators. |
| Per-incoming-task dynamic placement | Partially implemented | Decisions are made once per workload-class module at application startup; individual arriving tuples are not independently rescheduled. |
| Cloud-only, heuristic, AI strategies | Implemented and tested | Three policies share the hard filter. The 27-run batch explicitly forced heuristic fallback for every AI decision; a separate live baseline run produced four valid choices, followed by matched live comparisons under `congested` and `untrusted-b` (24 valid choices, no fallback). |
| State features: CPU, RAM, latency, bandwidth, data, deadline, trust | Implemented and tested | `TaskPlacementPolicy` creates the state and estimate from simulator host/device values and declared task profile. |
| Hard filtering for CPU, RAM, availability, sensitive-task trust, and deadline | Implemented and tested | `CandidateEligibility` / `PlacementAdvisor`; untrusted/down/scarce scenarios. |
| Reject/defer when no eligible placement exists | Implemented and tested | `results/validation/decisions.csv` records `defer` for all task classes when `no-feasible` marks all nodes unavailable. |
| AI response cannot override filters; invalid response fallback | Implemented and tested | Provider receives eligible candidates only; result is checked against valid actions; the controlled `-ForceAiFallback` experiment uses deterministic fallback. |
| Gemini Decision 1 integration | Implemented and tested | Live baseline smoke test recorded four valid choices; matched live comparison recorded 24 valid choices across `congested` and `untrusted-b`, with zero fallbacks. Gemini selected the same destinations as the heuristic; this shows integration, not a performance improvement. |
| Jev and Gemini identity/availability/pricing/limits investigation | Partially implemented | Gemini model ID and API were verified and called live. Jev details are based on its public documentation and Jev is not integrated; confirm current terms before use. |
| Variable and changing network latency/bandwidth | Implemented and tested | Fog B link changes at 60/80 seconds; runtime CSV and logs capture changes. Placement is decided at application startup, so these later link changes affect simulated traffic, not a subsequent placement decision. |
| Placement decisions adapt to changing link conditions | Not implemented | There is no placement decision after the application-startup mapping; changed links affect tuple traffic and measured network cost only. |
| Network usage and communication cost | Partially implemented | iFogSim `NetworkUsageMonitor` is collected; it is latency × tuple-size units, not actual bytes or packet-level congestion. |
| Trust/unavailable node scenarios and violation count | Implemented and tested | Eligibility flags exclude candidates before advice; violations are logged. No packet attacks are modeled. |
| Actual TLS/firewall/packet inspection security | Not implemented | Out of scope for iFogSim2 abstraction; real deployment controls are documented separately. |
| Completion time, deadline satisfaction, CPU/RAM, load, overhead, fallback | Implemented and tested | CSV emitted by completed simulation; CPU/RAM are averages from 1-second samples across hosts (179 samples/run); pending tasks excluded from deadline denominator. |
| Repeated same-condition strategy comparisons with fixed seeds | Implemented and tested | Main 27-run batch (`results/final-statistical-comparison`) uses matched strategies/scenarios/seeds, with heuristic fallback for all AI decisions. A separate 18-run live batch (`results/live-ai-final`) compares all three strategies under `congested` and `untrusted-b` for seeds 42–44; its 24 Gemini choices were valid with no fallback. |
| Python Pandas/Matplotlib analysis and charts | Implemented and tested | `evaluation/analyze.py`; run after experiment batch. |
| Automated decision-policy tests | Implemented and tested | `scripts/test.ps1` passes 17 assertions covering filters, valid/invalid AI actions, fallback, and defer behavior. |
| Interactive local UI for selecting runs and viewing comparisons | Implemented and tested | Streamlit AppTest rendered the dashboard and executed a baseline run; results appeared under `results/ui`. |
| Separate simulation and AI decision time | Implemented and tested | Decision-level latencies and run-level overhead/end-to-end estimates are recorded in `results/live-ai-final` and the separate baseline smoke data in `results/ui`. |
| README, architecture, technical report, team split | Implemented | `README.md`, Mermaid architecture and `docs/TECHNICAL_REPORT.md`. |
| Final presentation structure | Implemented | `docs/PRESENTATION_OUTLINE.md` provides the talk sequence; slide deck remains a student presentation task after live-provider evaluation. |
| Reproducible build without upstream archive duplication | Implemented and tested | The JDK 21 build produced `build/classes`; upstream deprecation/unchecked warnings are present. This environment intermittently prints a ZipFS `AccessDeniedException` while closing a dependency JAR, though the build exits successfully and writes classes. |
