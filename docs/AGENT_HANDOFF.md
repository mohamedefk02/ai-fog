# AI-Fog project handoff

This file gives a new coding agent enough context to continue the project without re-discovering its architecture, evidence, and limitations. Follow the repository-level [AGENTS.md](../AGENTS.md) before editing.

## Goal

AI-Fog compares placement of recurring workload classes on Fog A, Fog B, or Cloud in an iFogSim2 simulation. It compares cloud-only, deterministic heuristic, and AI-assisted choices under the same hard resource, deadline, availability, and trust filters. Java runs the simulation and placement logic; Python produces analysis and charts.

## Current architecture

```mermaid
flowchart LR
    T[Task class and simulator state] --> F[Constraint filter]
    F --> A[PlacementAdvisor]
    A -->|cloud / heuristic| P[iFogSim2 ModulePlacement]
    A -->|AI| C[Simulator mTLS client]
    C -->|mTLS, loopback only| G[Decision gateway]
    G -->|HTTPS| M[Gemini Decisions API]
    M --> G
    G --> C
    C -->|valid choice| P
    C -->|error / invalid response| H[Deterministic heuristic fallback]
    H --> P
    P --> N[Fog A / Fog B / Cloud]
    G --> L[Security audit CSV]
    N --> R[Simulation CSV metrics]
```

The actual code is in `src/main/java/edu/ai_fog/`:

- `decision/`: provider-neutral `DecisionEngine`, hard eligibility, heuristic fallback, Gemini API adapter.
- `security/`: TLS context setup, secure HTTP client, loopback HTTPS gateway, and gateway process entry point.
- `simulation/`: topology, workloads, network conditions, metrics, and the `ModulePlacement` integration.
- `TaskPlacementPolicy` decides once per application module/workload class at startup. It does not reschedule every incoming tuple, and later link changes do not trigger another placement decision.

## Student responsibilities

- **Student 1:** iFogSim2 build/source, topology, workload, changing links, placement integration, trust/availability scenarios, and simulator metric semantics.
- **Student 2:** provider-neutral decision interface, Gemini adapter, response validation/fallback, API latency audit, Python analysis, and comparison charts.
- **Shared:** review interfaces, run matched experiments, interpret the CSV evidence, and prepare the presentation/report.

Keep changes integrated in the same simulator. Do not create a second isolated prototype.

## Security implementation

For an AI run with `GEMINI_API_KEY` configured, `scripts/run.ps1`:

1. Loads the project `.env` if needed.
2. Calls `scripts/prepare-security.ps1` to create self-signed local development identities on first use. Private stores are under ignored `.security/`; their random password is stored in ignored `.env`.
3. Starts `DecisionGatewayMain` as a hidden process bound to `127.0.0.1`.
4. Uses a client certificate from the simulator JVM and server-certificate validation for mutual TLS.
5. Removes `GEMINI_API_KEY` from the simulator process before starting the simulation. The gateway uses the key to call Gemini over HTTPS.
6. Stops both the gateway launcher and JVM after the simulation and checks that the local port is closed.

The gateway acts as an **application-layer firewall**: it accepts only the expected method, endpoint, and JSON content type; limits request size and rate; validates schema, types, ranges, node IDs, and actions; rechecks resource/deadline/trust/availability eligibility against the state submitted by the authenticated simulator; recomputes and checks the reported estimate; and audits accepted/rejected requests without storing payloads or API keys. It does not maintain an independent inventory of simulated nodes, so the simulator's declared trust/resource state remains the source of truth.

The gateway decrypts TLS and then inspects the parsed JSON. That is request validation at the service boundary; it is not packet capture or deep packet inspection. The simulator’s Fog/Cloud links remain iFogSim abstractions. No Windows Defender Firewall rule, remote service access, CA-managed identity, certificate rotation/revocation, or production hardening is configured. Do not claim those are implemented.

Security design references are in the README and include OWASP service authentication and input validation guidance, plus the Java 21 `HttpsServer` API.

## Evidence and test status

- `scripts/test.ps1` passed **17 placement-policy assertions** and **12 security assertions**. The security test uses a fake decision provider; it does not call Gemini. It covers authenticated mTLS, rejection without the client identity, allowed paths/methods, malformed and oversized requests, ineligible/tampered candidate inputs, and audit behavior.
- Two separate live baseline smoke runs passed **8 of 8 Gemini decisions** through the new mTLS gateway with no fallback. Request/audit evidence is under `results/security-gateway-live-smoke-final`. These runs validate integration; they are not a performance experiment.
- The 27-run main statistical batch is `results/final-statistical-comparison`; all AI decisions were forced to the local heuristic fallback.
- The matched live Gemini comparison is `results/live-ai-final`: 18 simulations (three strategies × two scenarios × three seeds), 24 valid Gemini choices, zero fallback. Gemini chose the same destinations as the heuristic; the data showed no placement performance improvement.
- The earlier four-choice live baseline smoke is archived separately in `results/live-gemini-baseline`.

Never merge these batches or relabel fallback decisions as live Gemini results. Re-run analysis with `python evaluation/analyze.py` only against the intended input directory.

## Run and test

From the repository root in PowerShell:

```powershell
.\scripts\build.ps1
.\scripts\test.ps1
.\scripts\run.ps1 -Strategy heuristic -Scenario baseline -Run 1 -Seed 42
```

For a live Gemini decision run, configure `.env` and use `-Strategy ai`. The runner starts and stops the secure gateway. `-ForceAiFallback` deliberately disables external calls for controlled fallback experiments. Do not run a live-provider experiment just to test the local TLS/unit-test path; the automated security suite uses a fake provider.

The JDK 21 build can print an upstream ZipFS `AccessDeniedException` during compiler shutdown even when compilation exits successfully. Check the command exit code and test summary rather than treating that diagnostic alone as the result.

## Documentation map

- `README.md`: architecture, setup, experiment workflow, and security boundary.
- `docs/USER_GUIDE.md`: step-by-step UI/CLI usage.
- `docs/TECHNICAL_REPORT.md`: English methodology, evidence, results, limitations.
- `docs/RAPPORT_PARTIE_PRATIQUE.md`: French practical report.
- `docs/TRACEABILITY.md`: requirement-by-requirement status.
- `docs/PRESENTATION_OUTLINE.md`: final presentation structure.
- `AI-Fog_Intelligent_Task_Offloading_Project.md`: original project specification; preserve it as the source of requirements.
