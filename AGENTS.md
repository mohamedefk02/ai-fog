# Instructions for coding agents

## Start here

Read [README.md](README.md), [the project handoff](docs/AGENT_HANDOFF.md), and the relevant implementation notes before making changes. The original assignment/specification is [AI-Fog_Intelligent_Task_Offloading_Project.md](AI-Fog_Intelligent_Task_Offloading_Project.md); treat it as requirements, not as a generated report to overwrite.

## Project facts

- Windows project; use PowerShell commands. The project builds with JDK 21 and vendors iFogSim2 under `vendor/iFogSim2`.
- Java simulation and placement code is under `src/main/java/edu/ai_fog`; Python analysis and Streamlit UI are under `evaluation`.
- Placement is made once per workload-class module at application startup. Do not describe or implement it as dynamic per-tuple scheduling unless the architecture is deliberately changed and re-evaluated.
- The live AI route is simulator → local HTTPS decision gateway over mutual TLS → Gemini Decisions API over HTTPS. The API key belongs to the gateway process and is removed from the simulator process during a secure run.
- The gateway’s application firewall validates requests after TLS termination. It does not inspect arbitrary network packets.
- Fog/Cloud trust and availability remain simulator eligibility metadata. The local gateway does not encrypt iFogSim links, add an OS firewall rule, or provide production PKI.
- Keep the experiment evidence separate: 27 matched statistical runs used forced heuristic fallback; an 18-run matched live comparison has 24 valid Gemini decisions; a separate two-run secure-gateway smoke produced eight valid Gemini decisions. Do not combine these datasets or present smoke runs as statistical performance evidence.

## Development rules

- Inspect existing code before editing. Preserve user changes and the current workspace state; do not reset, clean, or overwrite files blindly.
- Make focused changes and keep Student 1 / Student 2 interfaces integrated.
- Never put API keys or generated private keys in source control. `.env` and `.security/` are ignored. Do not print or quote secret values in logs or responses.
- Use deterministic fallback when an AI response, gateway, or certificate setup is unavailable. Do not let model output bypass the placement constraints.
- Do not claim that tests or experiments passed unless you ran them. Do not invent data.
- Avoid adding dependencies or modifying vendored iFogSim2 unless required and justified.
- Keep the documented boundary accurate: loopback mTLS and application-level request inspection protect the orchestration API; Fog/Cloud network security remains outside this simulator implementation.

## Useful commands

```powershell
.\scripts\build.ps1
.\scripts\test.ps1
.\scripts\run.ps1 -Strategy heuristic -Scenario baseline -Run 1 -Seed 42
```

`scripts/test.ps1` runs 17 placement-policy assertions and 12 security-boundary assertions. The security tests use a fake provider and make no Gemini calls. Live Gemini calls require an available API key and outbound network access; use them only when the task requires live-provider validation.

The JDK 21 compiler may print a ZipFS `AccessDeniedException` while closing an upstream dependency JAR even when it exits successfully and emits classes. Report the actual exit code and test outcome separately.
