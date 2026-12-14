# AI-Fog: AI-assisted task offloading in iFogSim2

This repository contains a reproducible Java simulation and Python analysis pipeline. The placement hook is iFogSim2's `ModulePlacement`; decisions are made by an orchestration component before application modules are created on Fog Node A, Fog Node B, or the cloud. The project is a simulation study, not a production orchestrator.

For copy-ready setup and usage instructions, see the [step-by-step user guide](docs/USER_GUIDE.md).
The French practical report is available in [Rapport pratique — AI-Fog](docs/RAPPORT_PARTIE_PRATIQUE.md).

## Architecture

```mermaid
flowchart LR
  S[IoT sensors / workload classes] --> I[iFogSim2 application]
  I --> C[State and candidate builder]
  C --> F[Hard constraint filter<br/>CPU, RAM, deadline, trust, availability]
  F --> D[PlacementAdvisor]
  D -->|cloud| CL[Cloud]
  D -->|heuristic| H[Lowest estimated completion]
  D -->|AI| G[Gemini Decisions API]
  G -->|invalid, timeout, unavailable| H
  H --> P[ModulePlacement adapter]
  D --> P
  P --> N[Fog A / Fog B / Cloud]
  N --> M[CSV metrics and decision audit]
  M --> A[Python / Pandas / Matplotlib]
```

## Prerequisites

- Windows PowerShell 5.1 or PowerShell 7.
- JDK 21 (the provided environment was verified with `javac 21.0.11`).
- Python 3.10+ with Pandas, Matplotlib, and Streamlit 1.49+. The provided environment has Python 3.11, Pandas 3.0.3, Matplotlib 3.10.9, and Streamlit 1.57.0.
- Internet access and a Gemini API key only if you want to run live Gemini decisions.

Install the Python analysis dependencies in a virtual environment:

```powershell
py -3 -m venv .venv
.\.venv\Scripts\python -m pip install -r requirements.txt
```

iFogSim2's upstream repository is [Cloudslab/iFogSim](https://github.com/Cloudslab/iFogSim). Its upstream README describes the simulator and examples. This project vendors the upstream source, JARs, and license under `vendor/iFogSim2` so the simulation can build without cloning dependencies. The `ModulePlacement` extension point and `Controller.submitApplication` call are used directly.

## Build and run

From this directory:

```powershell
.\scripts\build.ps1
.\scripts\run.ps1 -Strategy heuristic -Scenario baseline -Run 1 -Seed 42
```

For an interactive local dashboard, install the Python requirements and start Streamlit:

```powershell
py -3 -m venv .venv
.\.venv\Scripts\python -m pip install -r requirements.txt
.\.venv\Scripts\python -m streamlit run evaluation\app.py
```

The dashboard opens in your browser. Choose a scenario and strategy, then press **Run simulation**. Enable **Run all three strategies with the same seed** for a direct comparison. It builds Java sources automatically if needed, records UI runs under `results/ui`, and displays the metric table, chart, and placement audit. You can also rebuild from the sidebar. The app runs locally; keep any Gemini key in the launching shell's environment.

Strategies are `cloud`, `heuristic`, and `ai`. Scenarios are `baseline`, `high-latency`, `scarce`, `untrusted-b`, `fog-a-down`, `congested`, `high-load`, and `no-feasible`. The last marks all nodes unavailable to verify explicit defer behavior. The simulator writes `metrics.csv`, `decisions.csv`, and `network_conditions.csv` into `results` by default.

To use Gemini, put the key in the ignored `.env` file at the project root (copy `.env.example` if needed):

```powershell
Copy-Item .env.example .env
# Edit .env and replace the placeholder GEMINI_API_KEY value.
python -m streamlit run evaluation\app.py
```

The dashboard loads `.env` without displaying its values and passes the environment to the Java process. Existing shell variables take precedence. Keep `.env` private; it is listed in `.gitignore`. `scripts/run.ps1` also reads `.env` for direct command-line runs when the variables are not already set in the shell. The adapter uses Google's Decisions API and validates the returned `choice` against the filtered valid-action list. Network failures, malformed replies, and unknown choices take the deterministic fallback. A live baseline smoke run succeeded with four valid Gemini choices; see the technical report for its measured response times. This single run is integration evidence, not sufficient evidence of a general AI performance improvement.

## Experiments and analysis

Run the default repeated comparison (3 scenarios × 3 seeds × 3 strategies):

```powershell
.\scripts\run-experiments.ps1
python evaluation\analyze.py --input results\experiment --output results\experiment\analysis
```

Use `-Scenarios @('baseline','high-latency','scarce','untrusted-b','fog-a-down','congested','high-load')` for a broader scenario sweep. Use `-Seeds @(42,43,44,45,46)` to increase repetitions. Only execute one experiment batch at a time in an output folder; CSVs append rows.

Each simulation runs in its own JVM. Seeds vary the task arrival jitter; each strategy within a scenario receives the same seed. The workload has four repeating task classes: small, compute-heavy, deadline-sensitive, and sensitive-data. The last class requires a trusted node. All strategies share the same deadline, trust, availability, CPU, and RAM filter; the cloud baseline selects cloud only when cloud passes that filter, otherwise it defers.

## Metrics and interpretation

- `completed_tasks` counts completed workload tuple instances delivered to an associated actuator, not the four module definitions.
- Completion time begins at sensor emission and ends at actuator delivery. Deadline satisfaction is computed over completed instances; tasks still pending at the simulation stop are not in that denominator.
- `network_monitor_units_raw` and its per-second value come from iFogSim's `NetworkUsageMonitor` (CloudSim's latency × tuple-size monitor units), not a packet-level byte counter. Do not interpret it as literal bytes transferred.
- CPU and RAM utilization are 1-second samples averaged across all hosts and the full simulation. The CSV records the sample count. Cloud energy is the CloudSim/iFogSim device energy estimate.
- Decision response time measures the AI call when configured. `decision_overhead_ms` is mean decision latency over decision attempts; `end_to_end_avg_ms` adds it to mean task completion latency as a simple overhead estimate.
- Changing Fog B uplink latency and bandwidth is applied at simulation seconds 60 and 80. `congested` and `high-latency` use the larger congestion profile. This does not emulate packet queues or TCP congestion control.
- If the API key is absent, AI strategy uses a clearly recorded heuristic fallback. Those runs test the integration/fallback path, not whether an LLM improves placement.

The underlying simulator models application tuples, module execution, device resources, and network delay/usage abstractions. It is not a packet-level security testing platform. Trust and node availability are scenario metadata enforced before the decision engine. No TLS handshake, firewall, packet inspection, or attack traffic is simulated. In a real deployment, protect the orchestration API with TLS 1.2+ (prefer mutual TLS between trusted services), short-lived scoped credentials, secret storage/rotation, request authentication, and audit logging; the Gemini key should remain server-side and must not be sent to fog nodes.

## Student work split

- **Student 1:** iFogSim2 source/build, topology, application workload, changing network links, placement hook, trust/availability scenarios, and CloudSim metric semantics.
- **Student 2:** provider-neutral interface, Gemini adapter, candidate validation/fallback, result analysis, and plots.
- **Shared:** review placement assumptions, run identical scenarios/seeds, inspect decisions and CSVs, interpret results, prepare report/demo.

## AI provider investigation

The API adapter targets Google's **Gemini Decision 1** (`gemini-decision-1`), a bounded-choice API rather than unconstrained prose. The current public announcement lists $0.10 per million input tokens, no output-token charge, and a no-cost prototyping tier; its reported end-to-end latency is 150–250 ms. These are provider statements, not measurements from this project. Check the linked docs for current rate limits, pricing, model availability, request contract, and account eligibility before an experiment. The adapter uses an environment key and returns only a choice.

The specification's **Jev** name is ambiguous. The public service at [jev-ai.org](https://jev-ai.org/docs/) advertises a Jev decision API with model IDs including `jev-1.13`, `jev-1.14`, and `jev-latest`, with structured choice decisions. Its public docs describe bearer-key authentication, a default limit of 60 requests/minute and 10,000 decisions/day, billed input tokens with free output, and typical p50 latency around 0.2 s. These are that site's claims; this repository does not integrate or independently validate the service, operator identity, account availability, or commercial terms. It should not be presented as a Google/TypeSafe product. Gemini was chosen for this implementation because Google's documented Decisions API supplies a constrained choice response; Jev remains a candidate for a separately authenticated provider adapter.

## Repository layout

- `vendor/iFogSim2`: upstream simulator source/JARs/license.
- `src/main/java/edu/ai_fog/decision`: candidate model, Gemini adapter, hard constraints and fallback advisor.
- `src/main/java/edu/ai_fog/simulation`: topology, workload, placement integration, network profile, metrics.
- `scripts`: build, single-run, and repeated-experiment PowerShell entry points.
- `evaluation/analyze.py`: CSV summaries and comparison charts.
- `scripts/test.ps1`: automated decision-policy checks (17 assertions).
- `evaluation/app.py`: local interactive Streamlit dashboard.
- `docs`: technical report and requirements traceability.
- `results/experiment`: generated results; do not hand-edit result CSVs.

## Known limitations

Module placement represents a workload class, while each sensor emits repeated tuple instances. Candidate resource capacity is reserved per placed module before simulation; the prototype does not implement runtime migration or per-tuple rescheduling. Estimated completion time is a stated approximation using tuple CPU length, configured module MIPS, link latency, and data size/bandwidth. Actual completion timing is measured separately in simulation. The Gemini adapter has been exercised with live API calls; model comparisons in `results/live-ai-final` are separate from the 27-run fallback batch in `results/final-statistical-comparison`.

See [the technical report](docs/TECHNICAL_REPORT.md) for methodology, current batch output, the live Gemini smoke run, interpretation, and limitations; [the traceability checklist](docs/TRACEABILITY.md) maps requirements to implementation and evidence.
