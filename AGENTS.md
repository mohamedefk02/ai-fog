# Instructions for coding agents

## Start here

Read [README.md](README.md), [the project handoff](docs/AGENT_HANDOFF.md), and the relevant implementation notes before making changes. The original assignment/specification is [AI-Fog_Intelligent_Task_Offloading_Project.md](AI-Fog_Intelligent_Task_Offloading_Project.md); treat it as requirements, not as a generated report to overwrite.

## Project facts

- Windows project; use PowerShell commands. The project builds with JDK 21 and vendors iFogSim2 under `vendor/iFogSim2`.
- Java simulation and placement code is under `src/main/java/edu/ai_fog`; Python analysis and Streamlit UI are under `evaluation`.
- Placement is made once per workload-class module at application startup. Do not describe or implement it as dynamic per-tuple scheduling unless the architecture is deliberately changed and re-evaluated. The `ai` strategy is per-task; `ai-global`, `local-search`, and `oracle` decide the whole workload-class assignment at that same startup point.
- The live AI route is simulator → local HTTPS decision gateway over mutual TLS → Gemini Decisions API over HTTPS. The API key belongs to the gateway process and is removed from the simulator process during a secure run. Per-task AI uses `/v1/decision`; global AI uses `/v1/plan` and may choose only among complete feasible assignments validated by the gateway.
- The gateway’s application firewall validates requests after TLS termination. It does not inspect arbitrary network packets.
- Fog/Cloud trust and availability remain simulator eligibility metadata. The local gateway does not encrypt iFogSim links, add an OS firewall rule, or provide production PKI.
- Keep the experiment evidence separate: 27 matched statistical runs used forced heuristic fallback; an 18-run matched live per-task comparison has 24 valid Gemini decisions; a two-run secure-gateway smoke produced eight valid Gemini decisions; a separate global comparison (`results/global-comparison-aligned` plus `results/global-comparison-ai`) covers six scenarios × seeds 42–44 and has 72 valid global decisions, with `ai-global` matching the exhaustive oracle in 18/18 runs. Do not combine these datasets or present smoke runs as statistical performance evidence.
- The global AI result depends on prompt wording. The aligned prompt states the completion-time objective explicitly; an earlier prompt that also weighted balanced load produced worse placements. Report both rather than hiding the earlier variant.

## Development rules

- Inspect existing code before editing. Preserve user changes and the current workspace state; do not reset, clean, or overwrite files blindly.
- Make focused changes and keep Student 1 / Student 2 interfaces integrated.
- Never put API keys or generated private keys in source control. `.env` and `.security/` are ignored. Do not print or quote secret values in logs or responses.
- The AI strategies are AI-only: if the provider, gateway, or certificate setup is unavailable, or the response is invalid, abort the run with a clear error and non-zero exit. Do not substitute a heuristic. Do not let model output bypass the placement constraints. `local-search` and `oracle` are deterministic baselines, not AI fallbacks.
- Do not claim that tests or experiments passed unless you ran them. Do not invent data.
- Avoid adding dependencies or modifying vendored iFogSim2 unless required and justified.
- Keep the documented boundary accurate: loopback mTLS and application-level request inspection protect the orchestration API; Fog/Cloud network security remains outside this simulator implementation.

## Useful commands

```powershell
.\scripts\build.ps1
.\scripts\test.ps1
.\scripts\run.ps1 -Strategy heuristic -Scenario baseline -Run 1 -Seed 42
```

`scripts/test.ps1` runs 17 placement-policy, 17 global-planner, and 17 security-boundary assertions. The tests use fake providers and make no Gemini calls. Live Gemini calls require an available API key and outbound network access; use them only when the task requires live-provider validation.

The JDK 21 compiler may print a ZipFS `AccessDeniedException` while closing an upstream dependency JAR even when it exits successfully and emits classes. Report the actual exit code and test outcome separately.
