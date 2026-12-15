# AI-Fog: step-by-step run and usage guide

This guide covers setup, the interactive dashboard, direct simulation runs, repeated experiments, and result interpretation. Commands below are for **Windows PowerShell** and should be run from the project root (the folder containing `scripts`, `src`, and `vendor`).

## 1. Check prerequisites

Install or confirm:

- JDK 21 with `java` and `javac` available on `PATH`.
- Python 3.10 or newer with the Python launcher (`py`) or `python` available.
- A Gemini API key if you want to run `ai` or `ai-global`. Without it, those strategies stop with an error; `cloud`, `heuristic`, `local-search`, and `oracle` still run.

Check Java and Python:

```powershell
java -version
javac -version
python --version
```

The iFogSim2 source and dependency JARs are included under `vendor/iFogSim2`; a separate simulator download is not required.

## 2. Install Python packages

Create a virtual environment and install the UI and chart dependencies:

```powershell
py -3 -m venv .venv
.\.venv\Scripts\python -m pip install -r requirements.txt
```

If the virtual environment already exists, skip its creation and run only the `pip install` command.

## 3. Configure Gemini (optional)

The dashboard reads the `.env` file in the project root. If you have not created it, copy the example:

```powershell
Copy-Item .env.example .env
notepad .env
```

Set `GEMINI_API_KEY` to your key and leave `GEMINI_MODEL=gemini-decision-1`. Save and close the file. Do not share or commit `.env`; Git ignores it. The dashboard displays only whether a key was found, not its value.

If you just edited `.env` while the dashboard was already open, stop the dashboard with **Ctrl+C** and restart it in step 5.

## 4. Build the Java project

From the project root:

```powershell
.\scripts\build.ps1
```

The build compiles the vendored iFogSim2 and AI-Fog Java sources into `build/classes`. A successful build ends with `Compiled classes:`. Existing deprecation warnings come from upstream iFogSim2 code.

The dashboard builds automatically when no current build exists and also has a **Rebuild Java project** button.

## 5. Start and use the interactive dashboard

Start Streamlit:

```powershell
.\.venv\Scripts\python -m streamlit run evaluation\app.py
```

Streamlit opens a local browser page, normally at `http://localhost:8501`. Leave the PowerShell window running while you use the dashboard.

In the sidebar:

1. Select a **Scenario**.
2. Select a **Strategy**: `cloud`, `heuristic`, `local-search`, `oracle`, `ai`, or `ai-global`.
3. Set the **Run number** and **Random seed**.
4. To compare strategies under matching conditions, check **Run every strategy with the same seed (live AI calls included)**.
5. Click **Run simulation** and wait for it to finish.
6. Choose a scenario and metric in the results section to view a chart. Inspect **Placement decision audit** for chosen nodes, allowed actions, provider status, and validation errors.
7. Repeat with other scenarios or seeds. Use a new run number to make runs easier to distinguish.

The dashboard writes its own CSVs to `results/ui`. The dashboard passes the key to the runner, which starts the local gateway and removes the key from the simulator process; it is not written into those CSVs.

### What each dashboard choice means

**Strategy**

- `cloud`: place a workload on the cloud if it passes the shared constraints; otherwise defer it.
- `heuristic`: greedily place each workload class, in order, on the eligible node with the lowest estimated completion time. This is the original greedy baseline.
- `local-search`: start from the greedy assignment and improve it with single moves and swaps until no better feasible assignment is found. This is a stronger deterministic baseline.
- `oracle`: enumerate every feasible complete assignment and choose the one with the lowest total estimated completion time. This is the estimate-model optimum, not a live AI policy.
- `ai`: ask the configured Gemini model to choose an eligible node for each workload class separately. Failures abort the run; no heuristic fallback is used.
- `ai-global`: build all feasible complete workload-class assignments, send them to Gemini once, and apply the single assignment the model chooses. The gateway revalidates every option before the call. Failures abort the run.
- `local-search` and `oracle` are deterministic and need no API key. They exist to separate the benefit of a global formulation from the benefit of using an LLM.

**Scenario**

- `baseline`: normal device capacities and trust settings. Fog B still gets a temporary link profile change at simulated seconds 60 and 80, so it includes a changing-network condition.
- `high-latency`: increases the initial Fog A and Fog B uplink latency, then applies a severe Fog B congestion profile at seconds 60 and 80.
- `scarce`: reduces CPU and RAM capacity on both fog nodes; the cloud keeps its normal capacity.
- `untrusted-b`: marks Fog B untrusted. Tasks requiring a trusted destination cannot be placed there.
- `fog-a-down`: marks Fog A unavailable to the placement filter; Fog B and the cloud can still be considered.
- `congested`: applies a stronger temporary Fog B latency/bandwidth change than baseline.
- `high-load`: sensors generate workload tuples at about twice the baseline frequency.
- `no-feasible`: marks every node unavailable. Every workload should be deferred, which demonstrates the no-destination case.

**Run number and random seed**

- `Run number` is just an ID written to the CSV so you can tell experiment repetitions apart. It does not change the simulation. In a comparison batch, all strategies should share one run number. Give the next repetition a new number so it is easy to identify.
- `Random seed` changes the small random variation in when workload tuples arrive. The same seed recreates the same arrival timing. Keep the seed the same while comparing strategies so one strategy does not get an easier workload. Change the seed for a new repetition with a different arrival pattern.

Example: compare `heuristic`, `local-search`, `oracle`, and `ai-global` using **run 1, seed 42**. Then repeat the comparison using **run 2, seed 43**. The first comparison is a fair head-to-head because its strategies share the same seed; the second is a separate repetition. `Run number` labels the rows, while `Seed` affects workload timing.

**Run every strategy with the same seed**

Runs all six strategies sequentially with the selected scenario, seed, and run number. The live AI strategies start the local gateway and call Gemini, so use this only when a key and network access are available. It is the easiest way to make a fair side-by-side comparison. If Gemini is unavailable, the affected AI run stops with an error and the batch stops.

**Show scenario and Chart metric**

- `Show scenario` filters the displayed runs to one scenario.
- `Chart metric` chooses which measured value is plotted for the displayed runs:
  - **Average completion time (ms):** elapsed simulated time from sensor emission until actuator delivery. Lower means faster completion.
  - **Deadline satisfaction (%):** percentage of completed workload instances that met their deadline. Higher means more completed work met its deadline. Instances still unfinished when simulation stops are not included in this percentage.
  - **Network monitor units per second:** iFogSim's estimate of communication use. Lower often means less communication cost in this simulation. These are abstract monitor units, not packet bytes or MB/s.
  - **Average CPU utilization / average RAM utilization:** mean host utilization from samples collected once per simulated second over the full run. `resource_sample_count` shows how many time samples were collected; these are not final snapshots.
  - **Cloud energy estimate:** the simulator's estimated cloud-device energy. Lower means less estimated cloud energy for that run.

## 6. Run one simulation from the command line (optional)

After building, run a single scenario and strategy:

```powershell
.\scripts\run.ps1 -Strategy heuristic -Scenario baseline -Run 1 -Seed 42
```

Valid strategies:

- `cloud`: choose the cloud when it passes the same eligibility checks used by the other policies.
- `heuristic`: greedily choose the eligible node with the lowest estimated completion time.
- `local-search`: greedy assignment improved by single moves and swaps.
- `oracle`: exhaustive optimum of the estimate model over complete feasible assignments.
- `ai`: ask Gemini to choose an eligible action per workload class. Requires `GEMINI_API_KEY`; failures stop the run with an error.
- `ai-global`: ask Gemini to choose one complete feasible assignment for all workload classes. Requires `GEMINI_API_KEY`; failures stop the run with an error.

Valid scenarios:

- `baseline`
- `high-latency`
- `scarce`
- `untrusted-b`
- `fog-a-down`
- `congested`
- `high-load`
- `no-feasible`

The command-line runner builds by default. After a successful build, you can avoid rebuilding for each run with `-SkipBuild`:

```powershell
.\scripts\run.ps1 -Strategy cloud -Scenario congested -Run 2 -Seed 42 -SkipBuild
```

**Note:** the command-line runner reads `.env` itself. For live Gemini runs, it starts the local mTLS gateway and keeps the provider key in the gateway process.

## 7. Run repeated comparisons and create charts

The experiment script compares the four keyless strategies (`cloud`, `heuristic`, `local-search`, `oracle`) with matching seeds across the default scenarios (`baseline`, `congested`, and `untrusted-b`), for 36 simulations total:

```powershell
.\scripts\run-experiments.ps1 -OutputDirectory results\experiment-run-2
```

To include the live global AI strategy, pass the strategy list explicitly. This batch runs six scenarios × three seeds × five strategies (90 simulations) and makes one Gemini call per `ai-global` run:

```powershell
.\scripts\run-experiments.ps1 `
  -OutputDirectory results\global-comparison-aligned `
  -Scenarios @('baseline', 'congested', 'untrusted-b', 'high-load', 'scarce', 'fog-a-down') `
  -Seeds @(42, 43, 44) `
  -Strategies @('cloud', 'heuristic', 'local-search', 'oracle', 'ai-global')
```

Use a new output directory for each batch because the CSV files append rows. To select other scenarios and seeds:

```powershell
.\scripts\run-experiments.ps1 `
  -OutputDirectory results\experiment-wide `
  -Scenarios @('baseline', 'high-latency', 'scarce', 'untrusted-b', 'fog-a-down', 'congested', 'high-load', 'no-feasible') `
  -Seeds @(42, 43, 44, 45, 46)
```

Analyze a batch and generate summary CSVs and PNG charts:

```powershell
.\.venv\Scripts\python evaluation\analyze.py `
  --input results\experiment-run-2 `
  --output results\experiment-run-2\analysis
```

The analysis output includes completion time, deadline satisfaction, network monitor usage, CPU/RAM run averages, decision overhead, end-to-end estimate, a placement summary, and an AI decision audit for both `ai` and `ai-global` when present. Decision overhead is reported separately; use `avg_completion_ms` when comparing placement quality ignoring AI latency.

## 8. Find and read the output

Each run directory contains:

- `metrics.csv`: completion, deadline, resource, network-monitor, and deferral metrics.
- `decisions.csv`: per-workload placement decision, valid actions, model/provider label, response time, validation, and error status.
- `network_conditions.csv`: runtime link-profile changes.
- `analysis/`: summary CSVs and comparison charts after running `analyze.py`.

Important interpretation notes:

- Workloads are recurring tuple flows grouped into four task classes; `completed_tasks` counts completed tuple instances, not just four unique task definitions.
- Deadline satisfaction is calculated over completed instances; pending work at simulation stop is not included in its denominator.
- CPU and RAM utilization are sampled once per simulated second and averaged across the hosts and run. The sample count is recorded in `resource_sample_count`; these values are temporal averages, not stop-time snapshots.
- The iFogSim network monitor values are simulator monitor units derived from latency and tuple size, not literal packet bytes.
- A failed AI run exits with an error and writes no metrics; it never records heuristic placements.
- Trust, availability, and sensitive-task eligibility on Fog/Cloud nodes remain simulated constraints. A separate local mTLS gateway protects live AI orchestration requests; it does not secure simulated Fog/Cloud links or simulate packet attacks.

## 9. Security controls used by live AI runs

The AI strategies with a configured key communicate with the decision service over mutual TLS on loopback. On first use, the runner creates local certificates under `.security/` and a random `AI_FOG_TLS_STORE_PASSWORD` entry in `.env`. Keep both private; `.security/` and `.env` are ignored by Git. The gateway listens only on `127.0.0.1`, authenticates the simulator certificate, validates the request schema, the eligible-node list, and every global plan option, and writes accepted/rejected security events to `security-audit.csv` in the run output folder. If `.env` does not exist yet, the certificate setup copies `.env.example` before creating the local TLS password. The Gemini API key is held by the gateway process, not the simulator process.

These controls secure the local orchestration-to-decision-service connection. They do not encrypt simulated Fog/Cloud links or add a Windows Defender Firewall rule. The gateway's application firewall checks the decrypted API request after TLS; this is not general packet capture or deep packet inspection. The development certificates are self-signed and must be replaced by managed certificates for a real distributed deployment.

Run `scripts/test.ps1` to exercise the mutual-TLS handshake and request checks with a fake provider; those automated tests do not call Gemini. A separate live smoke test passed eight Gemini decisions through the gateway, recorded in `results/security-gateway-live-smoke-final`.

## 10. Troubleshooting

**PowerShell cannot find `javac` or `java`:** install JDK 21 and add its `bin` directory to `PATH`, then open a new PowerShell window.

**The dashboard says no Gemini key was detected:** confirm `.env` is in the project root, that the variable is named exactly `GEMINI_API_KEY`, and restart Streamlit. Never paste the key into screenshots or logs.

**An AI strategy stopped with an error:** a missing key, provider error, timeout, invalid JSON, or invalid choice aborts the run; there is no fallback. Fix the key or provider and rerun.

**A placement is deferred:** inspect `valid_actions` and the scenario. In `no-feasible`, all nodes are deliberately unavailable, so defer is expected.

**Need to stop Streamlit:** focus its PowerShell window and press **Ctrl+C**.

## 11. Suggested first session

For a quick demonstration, build once, start the dashboard, run the baseline heuristic, then compare cloud and heuristic in the baseline scenario with the same seed. To show the main result, run `heuristic`, `local-search`, `oracle`, and `ai-global` on `baseline` with one seed: the global policies improve placement substantially, and `ai-global` is the only strategy expected to make a live provider call. Run the `ai` per-task strategy only when you want to show the older formulation. Next, run `congested` and `untrusted-b` to show network changes and trust filtering. Use `no-feasible` to demonstrate explicit defer behavior.
