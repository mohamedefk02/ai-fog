# AI-Fog project handoff

This file gives a new coding agent enough context to continue the project without re-discovering its architecture, evidence, and limitations. Follow the repository-level [AGENTS.md](../AGENTS.md) before editing.

## Goal

AI-Fog compares placement of recurring workload classes on Fog A, Fog B, or Cloud in an iFogSim2 simulation. It compares cloud-only, greedy heuristic, per-task AI, global local-search/oracle baselines, and whole-assignment global AI under the same hard resource, deadline, availability, and trust filters. Java runs the simulation and placement logic; Python produces analysis and charts.

## Current architecture

```mermaid
flowchart LR
    T[Task class and simulator state] --> F[Constraint filter / GlobalPlanner]
    F --> A[PlacementAdvisor / TaskPlacementPolicy]
    A -->|cloud / heuristic / local-search / oracle| P[iFogSim2 ModulePlacement]
    A -->|ai / ai-global| C[Simulator mTLS client]
    C -->|mTLS, loopback only| G[Decision gateway]
    G -->|/v1/decision or /v1/plan| M[Gemini Decisions API]
    M --> G
    G --> C
    C -->|valid choice| P
    C -->|error / invalid response| E[Abort run with error]
    P --> N[Fog A / Fog B / Cloud]
    G --> L[Security audit CSV]
    N --> R[Simulation CSV metrics]
```

The actual code is in `src/main/java/edu/ai_fog/`:

- `decision/`: provider-neutral `DecisionEngine` and `GlobalDecisionEngine`, hard eligibility, `GlobalPlanner` (greedy/local-search/oracle enumeration), AI error handling, Gemini adapters.
- `security/`: TLS context setup, secure HTTP clients, loopback HTTPS gateway, and gateway process entry point. The gateway exposes `/v1/decision` and `/v1/plan`.
- `simulation/`: topology, workloads, network conditions, metrics, and the `ModulePlacement` integration.
- `TaskPlacementPolicy` decides once per application module/workload class at startup. It does not reschedule every incoming tuple, and later link changes do not trigger another placement decision.

## Student responsibilities

- **Student 1:** iFogSim2 build/source, topology, workload, changing links, placement integration, trust/availability scenarios, and simulator metric semantics.
- **Student 2:** provider-neutral decision interface, Gemini adapter, response validation and error handling, API latency audit, Python analysis, and comparison charts.
- **Shared:** review interfaces, run matched experiments, interpret the CSV evidence, and prepare the presentation/report.

Keep changes integrated in the same simulator. Do not create a second isolated prototype.

## Security implementation

For an AI run with `GEMINI_API_KEY` configured, `scripts/run.ps1`:

1. Loads the project `.env` if needed.
2. Calls `scripts/prepare-security.ps1` to create self-signed local development identities on first use. Private stores are under ignored `.security/`; their random password is stored in ignored `.env`.
3. Starts `DecisionGatewayMain` as a hidden process bound to `127.0.0.1`; it serves `/v1/decision` for per-task AI and `/v1/plan` for global AI.
4. Uses a client certificate from the simulator JVM and server-certificate validation for mutual TLS.
5. Removes `GEMINI_API_KEY` from the simulator process before starting the simulation. The gateway uses the key to call Gemini over HTTPS.
6. Stops both the gateway launcher and JVM after the simulation and checks that the local port is closed.

The gateway acts as an **application-layer firewall**: it accepts only the expected method, endpoints, and JSON content type; limits request size (16 KiB for `/v1/decision`, 256 KiB for `/v1/plan`) and rate; validates schema, types, ranges, node IDs, and actions; rechecks resource/deadline/trust/availability eligibility against the state submitted by the authenticated simulator; recomputes and checks the reported estimate; and audits accepted/rejected requests without storing payloads or API keys. For `/v1/plan` it also validates that every option is a complete assignment over allowlisted nodes and rejects an infeasible option before the model sees it. It does not maintain an independent inventory of simulated nodes, so the simulator's declared trust/resource state remains the source of truth.

The gateway decrypts TLS and then inspects the parsed JSON. That is request validation at the service boundary; it is not packet capture or deep packet inspection. The simulator’s Fog/Cloud links remain iFogSim abstractions. No Windows Defender Firewall rule, remote service access, CA-managed identity, certificate rotation/revocation, or production hardening is configured. Do not claim those are implemented.

Security design references are in the README and include OWASP service authentication and input validation guidance, plus the Java 21 `HttpsServer` API.

## Evidence and test status

- `scripts/test.ps1` passed **17 placement-policy**, **17 global-planner**, and **17 security assertions**. The security test uses fake decision providers; it does not call Gemini. It covers authenticated mTLS, rejection without the client identity, allowed paths/methods, malformed and oversized requests, ineligible/tampered candidate inputs, infeasible global options, and audit behavior.
- Two separate live baseline smoke runs passed **8 of 8 Gemini decisions** through the mTLS gateway with no fallback. Request/audit evidence is under `results/security-gateway-live-smoke-final`. These runs validate integration; they are not a performance experiment.
- The historical 27-run main statistical batch is `results/final-statistical-comparison`; all AI decisions were forced to the local heuristic fallback (the fallback has since been removed from the code).
- The matched live per-task Gemini comparison is `results/live-ai-final`: 18 simulations (three strategies × two scenarios × three seeds), 24 valid Gemini choices, zero fallback. Per-task Gemini chose the same destinations as the heuristic; the data showed no placement performance improvement.
- The earlier four-choice live baseline smoke is archived separately in `results/live-gemini-baseline`.
- The matched global comparison is `results/global-comparison-aligned` (90 runs: cloud, heuristic, local-search, oracle, ai-global across six scenarios × seeds 42–44) plus `results/global-comparison-ai` (18 runs: per-task ai on the same grid). All **72 `ai-global` decisions were valid**. Under the aligned prompt, `ai-global` selected the exhaustive estimate optimum in **18/18 matched runs**; its metrics are identical to `oracle`/`local-search`. It beat greedy on 12/18, tied 6, lost 0, and reduced overall mean completion from 3,080 ms to 1,539 ms (−50.0%), network use from 1,466 to 244 units/s (−83.4%), and raised deadline satisfaction from 87.2% to 92.9%. The per-task `ai` strategy matched greedy exactly and added only decision overhead. An earlier prompt that also weighted "balanced node load" produced a different, non-optimal assignment (1,917 ms; `results/global-comparison`), which is retained as prompt-sensitivity evidence. Analysis is under `results/global-comparison-aligned/analysis`.

Never merge these batches or relabel fallback decisions as live Gemini results. Re-run analysis with `python evaluation/analyze.py` only against the intended input directory.

## Run and test

From the repository root in PowerShell:

```powershell
.\scripts\build.ps1
.\scripts\test.ps1
.\scripts\run.ps1 -Strategy heuristic -Scenario baseline -Run 1 -Seed 42
```

For a live Gemini decision run, configure `.env` and use `-Strategy ai` or `-Strategy ai-global`. The runner starts and stops the secure gateway. Both AI strategies require a configured key and abort with an error if Gemini is unavailable; there is no heuristic fallback. Do not run a live-provider experiment just to test the local TLS/unit-test path; the automated security suite uses fake providers.

The JDK 21 build can print an upstream ZipFS `AccessDeniedException` during compiler shutdown even when compilation exits successfully. Check the command exit code and test summary rather than treating that diagnostic alone as the result.

## Documentation map

- `README.md`: architecture, setup, experiment workflow, and security boundary.
- `docs/USER_GUIDE.md`: step-by-step UI/CLI usage.
- `docs/TECHNICAL_REPORT.md`: English methodology, evidence, results, limitations.
- `docs/RAPPORT_PARTIE_PRATIQUE.md`: French practical report.
- `docs/TRACEABILITY.md`: requirement-by-requirement status.
- `docs/PRESENTATION_OUTLINE.md`: final presentation structure.
- `AI-Fog_Intelligent_Task_Offloading_Project.md`: original project specification; preserve it as the source of requirements.
