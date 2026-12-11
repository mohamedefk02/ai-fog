# Requirements traceability

Status definitions: **Implemented and tested** means demonstrated by a build/runtime check in this workspace; **Partially implemented** means code exists but a required real-provider or breadth check is pending; **Not implemented** includes the reason.

| Requirement | Status | Evidence / limit |
|---|---|---|
| Official iFogSim2 source inspected; existing example runs | Implemented and tested | Upstream README/source inspected; upstream VRGameFog example ran on JDK 21. Vendored upstream files in `vendor/iFogSim2`. |
| Java simulator with one cloud and two fog nodes | Implemented and tested | `AiFogSimulation` builds topology; smoke run completed to 180 simulated seconds. |
| IoT workloads, varied CPU/data/deadlines | Implemented and tested | Four recurring task profiles in `TaskProfile`; tasks reached modules and actuators. |
| Cloud-only, heuristic, AI strategies | Implemented and tested | Three policies share the hard filter; experiment runs record all three. AI fallback path is tested, live AI remains pending. |
| State features: CPU, RAM, latency, bandwidth, data, deadline, trust | Implemented and tested | `TaskPlacementPolicy` creates the state and estimate from simulator host/device values and declared task profile. |
| Hard filtering for CPU, RAM, availability, sensitive-task trust, and deadline | Implemented and tested | `CandidateEligibility` / `PlacementAdvisor`; untrusted/down/scarce scenarios. |
| Reject/defer when no eligible placement exists | Implemented and tested | `results/validation/decisions.csv` records `defer` for all task classes when `no-feasible` marks all nodes unavailable. |
| AI response cannot override filters; invalid response fallback | Implemented and tested | Provider receives eligible candidates only; result is checked against valid actions; no-key experiment uses deterministic fallback. |
| Gemini Decision 1 integration | Implemented and tested | Live baseline smoke run recorded four valid Gemini choices and response times in `results/ui/decisions.csv`; no fallbacks. One run verifies integration, not general performance. |
| Jev and Gemini identity/availability/pricing/limits investigation | Partially implemented | Research notes and current docs linked in README; Jev not integrated. Recheck provider terms before project defense. |
| Variable and changing network latency/bandwidth | Implemented and tested | Fog B link changes at 60/80 seconds; runtime CSV and logs capture changes. |
| Network usage and communication cost | Partially implemented | iFogSim `NetworkUsageMonitor` is collected; it is latency × tuple-size units, not actual bytes or packet-level congestion. |
| Trust/unavailable node scenarios and violation count | Implemented and tested | Eligibility flags exclude candidates before advice; violations are logged. No packet attacks are modeled. |
| Actual TLS/firewall/packet inspection security | Not implemented | Out of scope for iFogSim2 abstraction; real deployment controls are documented separately. |
| Completion time, deadline satisfaction, CPU/RAM, load, overhead, fallback | Implemented and tested | CSV emitted by completed simulation; CPU/RAM are stop-time snapshots; pending tasks excluded from deadline denominator. |
| Repeated same-condition strategy comparisons with fixed seeds | Implemented and tested | `run-experiments.ps1` runs the same scenario/seed for all strategies. Broad sweep can be parameterized. |
| Python Pandas/Matplotlib analysis and charts | Implemented and tested | `evaluation/analyze.py`; run after experiment batch. |
| Interactive local UI for selecting runs and viewing comparisons | Implemented and tested | Streamlit AppTest rendered the dashboard and executed a baseline run; results appeared under `results/ui`. |
| Separate simulation and AI decision time | Implemented and tested | Simulation stop and per-decision response fields are separate; end-to-end estimate also emitted. Live provider time needs credentialed run. |
| README, architecture, technical report, team split | Implemented | `README.md`, Mermaid architecture and `docs/TECHNICAL_REPORT.md`. |
| Final presentation structure | Implemented | `docs/PRESENTATION_OUTLINE.md` provides the talk sequence; slide deck remains a student presentation task after live-provider evaluation. |
| Reproducible build without upstream archive duplication | Partially implemented | Build script compiles vendor source/JARs and project classes. JDK 21 emits a ZipFS `AccessDeniedException` while closing a classpath archive despite returning code 0 and producing runnable classes; investigate/avoid before handoff. |
