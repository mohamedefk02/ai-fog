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
  D -->|heuristic / local-search / oracle| H[GlobalPlanner deterministic baselines]
  D -->|ai / ai-global| C2[Simulator mTLS client]
  C2 -->|Mutual TLS on loopback| G[Local decision gateway]
  G -->|per-task choice| X[Gemini Decisions API]
  G -->|whole-assignment choice| X
  X -->|Choice response| G
  G --> C2
  C2 -->|invalid, timeout, unavailable| E[Abort run with error]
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

For the standalone French web interface (interactive architecture, strategy selection, AI system prompt editor, and comparison charts), install the Python requirements and start the local web server:

```powershell
py -3 -m venv .venv
.\.venv\Scripts\python -m pip install -r requirements.txt
.\.venv\Scripts\python evaluation\server.py
```

Open `http://127.0.0.1:8080` in your browser; UI runs are saved under `results/ui-web`. The legacy Streamlit dashboard (`.\.venv\Scripts\python -m streamlit run evaluation\app.py`) also remains available and records runs under `results/ui`. Both load `.env` locally without exposing `GEMINI_API_KEY`.

Strategies are `cloud`, `heuristic`, `ai`, `local-search`, `oracle`, and `ai-global`. The first three are the original per-module policies; `local-search` and `oracle` are stronger global baselines, and `ai-global` asks Gemini to choose one complete feasible assignment. Scenarios are `baseline`, `high-latency`, `scarce`, `untrusted-b`, `fog-a-down`, `congested`, `high-load`, `high-risk-b`, and `no-feasible`. The simulator now includes three fog nodes (`fog-a`, `fog-b`, `fog-c`) plus `cloud`, and exposes a per-node predicted failure-risk metric (`failure_risk` in `[0.0, 1.0]`, elevated to `0.82` on `fog-b` in `high-risk-b`) to the decision engines and mTLS gateway. `no-feasible` marks all nodes unavailable to verify explicit defer behavior. The simulator writes `metrics.csv`, `decisions.csv`, and `network_conditions.csv` into `results` by default.

To use Gemini, put the key in the ignored `.env` file at the project root (copy `.env.example` if needed):

```powershell
Copy-Item .env.example .env
# Edit .env and replace the placeholder GEMINI_API_KEY value.
python -m streamlit run evaluation\app.py
```

The dashboard loads `.env` without displaying its values. Existing shell variables take precedence. Keep `.env` private; it is listed in `.gitignore`. `scripts/run.ps1` reads `.env` for direct runs and, for live AI runs, starts a local mTLS gateway. It creates local certificates in ignored `.security/`; the Gemini key is passed to the gateway and removed from the simulator process while placement runs. The adapter uses Google's Decisions API and validates the returned `choice` against the filtered valid-action list. `ai` makes one bounded-choice call per workload class; `ai-global` makes one call for the whole workload-class assignment and submits only complete feasible options (see `GlobalPlanner`). Network failures, malformed replies, and unknown choices abort the AI run with an error; there is no heuristic fallback. A live baseline smoke run succeeded with four valid Gemini choices; see the technical report for its measured response times. This single run is integration evidence, not sufficient evidence of a general AI performance improvement.

## Experiments and analysis

Run the default matched deterministic comparison (3 scenarios × 3 seeds × 4 keyless strategies):

```powershell
.\scripts\run-experiments.ps1
python evaluation\analyze.py --input results\experiment --output results\experiment\analysis
```

To include the live global AI strategy in a matched comparison, add it explicitly:

```powershell
.\scripts\run-experiments.ps1 -OutputDirectory results\global-comparison-aligned `
  -Scenarios @('baseline','congested','untrusted-b','high-load','scarce','fog-a-down') `
  -Seeds @(42,43,44) `
  -Strategies @('cloud','heuristic','local-search','oracle','ai-global')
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
- The AI strategies require `GEMINI_API_KEY`. If it is absent, or the provider/gateway returns an error, the run stops with a clear error and writes no metrics; it does not fall back to a heuristic. `local-search` and `oracle` are deterministic global baselines and need no key.

### Global placement result (matched batch)

The main matched batch is `results/global-comparison-aligned`: six scenarios × seeds 42–44 for `cloud`, `heuristic`, `local-search`, `oracle`, and `ai-global` (18 runs per strategy, identical seeds). The per-task `ai` strategy was run on the same grid in the separate `results/global-comparison-ai` batch. Decision overhead is recorded separately and is **excluded** from completed-task timing, so the comparison is about placement quality, not API latency.

| Strategy | Mean completion ms | Deadline satisfaction % | Network units/s | Mean decision ms |
|---|---:|---:|---:|---:|
| cloud | 4,411.5 | 79.5 | 1,693.8 | 0.0 |
| heuristic | 3,080.4 | 87.2 | 1,465.8 | 0.0 |
| ai (per-task) | 3,080.4 | 87.2 | 1,465.8 | 680.1 |
| local-search | 1,539.3 | 92.9 | 243.8 | 0.0 |
| oracle | 1,539.3 | 92.9 | 243.8 | 0.0 |
| ai-global | **1,539.3** | **92.9** | **243.8** | 1,577.5 |

All 72 global AI decisions were valid. `ai-global` selected the exhaustive estimate optimum in **18 of 18 matched runs**: its completion, deadline, network, completed-task, and placement metrics are identical to `oracle` and `local-search`. Against the greedy heuristic it won 12 matched runs, tied 6, and lost 0 (mean paired improvement 1,541 ms). Overall it reduced mean completion by 50.0% (3,080.4 → 1,539.3 ms), network use by 83.4% (1,465.8 → 243.8 units/s), and raised completed tasks from 98.4 to 112.2 and deadline satisfaction from 87.2% to 92.9% versus the heuristic. The per-task `ai` strategy chose exactly the same destinations as the heuristic and added only decision overhead; the gain therefore comes from the global formulation, not from asking a language model per module. The prompt states the objective explicitly (minimum total estimated completion). An earlier prompt that also weighted "balanced node load" produced a different, non-optimal assignment (1,917.4 ms mean, and 2,965 ms on `high-load`), so the result is also evidence of prompt sensitivity: the model follows the stated objective, and an ambiguous objective yields a worse assignment. Full tables and charts are under `results/global-comparison-aligned/analysis`; the earlier prompt variant is preserved separately in `results/global-comparison`.

The iFogSim model still abstracts Fog/Cloud network links and trust/availability metadata; it does not simulate packet-level Fog/Cloud security or attack traffic. The separate live-AI gateway boundary has real local mTLS, request filtering, and audit controls described below.



## Security boundary

For live AI placement, `scripts/run.ps1` starts a separate HTTPS decision gateway bound only to `127.0.0.1`. The simulator authenticates with a client certificate and verifies the gateway certificate (mutual TLS). Local self-signed development certificates are generated by `scripts/prepare-security.ps1` and kept in ignored `.security/`; the script stores their password in the ignored `.env` file. These certificates are for this local demonstration, not production identity management.

The gateway applies an application-layer firewall: loopback-only listener, mTLS client authentication, POST/path/content-type allowlists, body limits (16 KiB for `/v1/decision`, 256 KiB for `/v1/plan`), a shared rate limit, strict JSON field/type/range checks, node/action allowlists, and a second CPU/RAM/deadline/trust/availability check against state supplied by the authenticated simulator (the simulator remains the state source of truth). It recomputes the completion estimate for every global option and audits accepted/rejected requests without storing request payloads or provider keys. After TLS termination it validates the decrypted JSON request; it does not perform general packet capture or deep packet inspection. Google API traffic continues to use HTTPS. The simulator does not send Fog/Cloud tuple packets over this gateway, and iFogSim's simulated links are unchanged. A distributed deployment would need managed certificates and host/network firewall rules for the actual service endpoints. The design follows the service-authentication guidance in the [OWASP Web Service Security Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/Web_Service_Security_Cheat_Sheet.html) and request-validation guidance in its [Input Validation Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/Input_Validation_Cheat_Sheet.html); the Java HTTPS server uses the JDK 21 [`HttpsServer`](https://docs.oracle.com/en/java/javase/21/docs/api/jdk.httpserver/com/sun/net/httpserver/HttpsServer.html) API.

Run `scripts/test.ps1` to test the decision constraints and security boundary. It runs 17 placement-policy, 17 global-planner, and 17 gateway-security assertions using deterministic fakes; it makes no Gemini calls. A separate live gateway smoke test also completed eight valid Gemini decisions across two runs; its audit and CSV evidence is in `results/security-gateway-live-smoke-final`.

## Student work split

- **Student 1:** iFogSim2 source/build, topology, application workload, changing network links, placement hook, trust/availability scenarios, and CloudSim metric semantics.
- **Student 2:** provider-neutral interface, Gemini adapter, candidate validation and error handling, result analysis, and plots.
- **Shared:** review placement assumptions, run identical scenarios/seeds, inspect decisions and CSVs, interpret results, prepare report/demo.

## AI provider investigation

The API adapter targets Google's **Gemini Decision 1** (`gemini-decision-1`), a bounded-choice API rather than unconstrained prose. The current public announcement lists $0.10 per million input tokens, no output-token charge, and a no-cost prototyping tier; its reported end-to-end latency is 150–250 ms. These are provider statements, not measurements from this project. Check the linked docs for current rate limits, pricing, model availability, request contract, and account eligibility before an experiment. The gateway uses an environment key and returns only a choice. When running an AI strategy with a configured key, the simulator contacts a separate local decision-gateway process over mutual TLS; the provider key remains in that gateway process.

The specification's **Jev** name is ambiguous. The public service at [jev-ai.org](https://jev-ai.org/docs/) advertises a Jev decision API with model IDs including `jev-1.13`, `jev-1.14`, and `jev-latest`, with structured choice decisions. Its public docs describe bearer-key authentication, a default limit of 60 requests/minute and 10,000 decisions/day, billed input tokens with free output, and typical p50 latency around 0.2 s. These are that site's claims; this repository does not integrate or independently validate the service, operator identity, account availability, or commercial terms. It should not be presented as a Google/TypeSafe product. Gemini was chosen for this implementation because Google's documented Decisions API supplies a constrained choice response; Jev remains a candidate for a separately authenticated provider adapter.

## Repository layout

- `vendor/iFogSim2`: upstream simulator source/JARs/license.
- `src/main/java/edu/ai_fog/decision`: candidate model, Gemini adapter, hard constraints and placement advisor.
- `src/main/java/edu/ai_fog/security`: local mTLS client/gateway, request filtering, and certificate-backed TLS setup.
- `src/main/java/edu/ai_fog/simulation`: topology, workload, placement integration, network profile, metrics.
- `scripts`: build, single-run, repeated-experiment, security setup, and test PowerShell entry points.
- `evaluation/analyze.py`: CSV summaries and comparison charts.
- `scripts/test.ps1`: automated policy, global-planner, and gateway checks (51 assertions).
- `evaluation/app.py`: local interactive Streamlit dashboard.
- `docs`: user guide, reports, requirements traceability, and [agent handoff](docs/AGENT_HANDOFF.md).
- `results/experiment`: generated results; do not hand-edit result CSVs.

## Known limitations

Module placement represents a workload class, while each sensor emits repeated tuple instances. Candidate resource capacity is reserved per placed module before simulation; the prototype does not implement runtime migration or per-tuple rescheduling. Estimated completion time is a stated approximation using tuple CPU length, configured module MIPS, link latency, and data size/bandwidth. Actual completion timing is measured separately in simulation. Gemini has been exercised both directly and through the local mTLS gateway. The gateway security suite uses fake providers; eight separate live decisions were accepted through the gateway. The matched global comparison in `results/global-comparison-aligned` is separate from the historical 27-run fallback batch in `results/final-statistical-comparison` and from the earlier prompt variant in `results/global-comparison`; do not combine them. Under the aligned prompt the global AI matches the estimate oracle exactly; the gain over greedy comes from the global formulation.

See [the technical report](docs/TECHNICAL_REPORT.md) for methodology, current batch output, the live Gemini smoke run, interpretation, and limitations; [the traceability checklist](docs/TRACEABILITY.md) maps requirements to implementation and evidence.
