"""Interactive local dashboard for the AI-Fog simulator."""
from __future__ import annotations

import os
import subprocess
from datetime import datetime
from pathlib import Path

import pandas as pd
import streamlit as st
from dotenv import load_dotenv


ROOT = Path(__file__).resolve().parents[1]
load_dotenv(ROOT / ".env", override=False)
RUN_SCRIPT = ROOT / "scripts" / "run.ps1"
BUILD_SCRIPT = ROOT / "scripts" / "build.ps1"
BUILD_DIR = ROOT / "build" / "classes"
RESULTS_DIR = ROOT / "results" / "ui"
METRICS_FILE = RESULTS_DIR / "metrics.csv"
DECISIONS_FILE = RESULTS_DIR / "decisions.csv"
SCENARIOS = [
    "baseline", "high-latency", "scarce", "untrusted-b", "fog-a-down",
    "congested", "high-load", "high-risk-b", "no-feasible",
]
STRATEGIES = ["cloud", "heuristic", "local-search", "oracle", "ai", "ai-global"]
METRICS = {
    "avg_completion_ms": "Average completion time (ms)",
    "deadline_satisfaction_pct": "Deadline satisfaction (%)",
    "network_monitor_units_per_s": "Network monitor units per second",
    "avg_cpu_utilization": "Average CPU utilization over the run",
    "avg_ram_utilization": "Average RAM utilization over the run",
    "cloud_energy": "Cloud energy estimate",
}


st.set_page_config(page_title="AI-Fog Lab", page_icon="🌫️", layout="wide")
st.title("AI-Fog Lab")
st.caption("Interactive iFogSim2 task-placement experiments")


def is_build_current() -> bool:
    stamp = BUILD_DIR / ".ui_build_stamp"
    if not stamp.exists():
        return False
    latest_source = max(
        (path.stat().st_mtime for path in (ROOT / "src" / "main" / "java").rglob("*.java")),
        default=0,
    )
    return BUILD_DIR.exists() and stamp.stat().st_mtime >= latest_source


def build_project() -> tuple[bool, str]:
    result = subprocess.run(
        ["powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", str(BUILD_SCRIPT)],
        cwd=ROOT,
        text=True,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        timeout=300,
        check=False,
    )
    if result.returncode == 0:
        BUILD_DIR.mkdir(parents=True, exist_ok=True)
        (BUILD_DIR / ".ui_build_stamp").touch()
    return result.returncode == 0, result.stdout


def run_simulation(strategy: str, scenario: str, run_id: int, seed: int) -> tuple[bool, str]:
    RESULTS_DIR.mkdir(parents=True, exist_ok=True)
    result = subprocess.run(
        [
            "powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", str(RUN_SCRIPT),
            "-Strategy", strategy, "-Scenario", scenario,
            "-Run", str(run_id), "-Seed", str(seed),
            "-OutputDirectory", str(RESULTS_DIR), "-SkipBuild",
        ],
        cwd=ROOT,
        text=True,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        timeout=300,
        check=False,
        env=os.environ.copy(),
    )
    return result.returncode == 0, result.stdout


with st.sidebar:
    st.header("Experiment controls")
    selected_scenario = st.selectbox("Scenario", SCENARIOS, key="run_scenario")
    selected_strategy = st.selectbox("Strategy", STRATEGIES, index=1, key="run_strategy")
    run_id = st.number_input("Run number", min_value=1, value=1, step=1, key="run_number")
    seed = st.number_input("Random seed", min_value=0, value=42, step=1, key="random_seed")
    compare = st.checkbox("Run every strategy with the same seed (live AI calls included)", value=False)
    run_button = st.button("Run simulation", type="primary", width="stretch")
    build_button = st.button("Rebuild Java project", width="stretch")

    if os.environ.get("GEMINI_API_KEY"):
        st.success("Gemini key detected in the app environment")
    else:
        st.warning("No Gemini key detected. AI strategies require a key and will stop with an error; cloud, heuristic, local-search and oracle still work.")
    st.caption("The API key is never displayed or written to the results files.")


if build_button:
    with st.spinner("Compiling iFogSim2 and AI-Fog..."):
        ok, output = build_project()
    (st.success if ok else st.error)("Build completed." if ok else "Build failed.")
    with st.expander("Build output", expanded=not ok):
        st.code(output or "No build output", language="text")


if run_button:
    strategies = STRATEGIES if compare else [selected_strategy]
    if not is_build_current():
        with st.spinner("Building Java sources before the first run..."):
            built, build_output = build_project()
        if not built:
            st.error("Build failed; simulation was not started.")
            with st.expander("Build output", expanded=True):
                st.code(build_output, language="text")
            st.stop()

    logs: list[str] = []
    failed = False
    progress = st.progress(0, text="Starting simulation batch...")
    for index, strategy in enumerate(strategies):
        progress.progress(index / len(strategies), text=f"Running {strategy} / {selected_scenario}...")
        ok, output = run_simulation(strategy, selected_scenario, int(run_id), int(seed))
        logs.append(f"=== {strategy} ===\n{output}")
        if not ok:
            failed = True
            st.error(f"Simulation failed for strategy: {strategy}")
            break
    progress.progress(1.0, text="Batch finished")
    st.session_state["last_run_log"] = "\n".join(logs)
    if not failed:
        st.success(f"Completed {len(logs)} run(s). Results saved under {RESULTS_DIR.relative_to(ROOT)}.")


if METRICS_FILE.exists():
    data = pd.read_csv(METRICS_FILE)
    if not data.empty:
        st.subheader("Recorded simulation runs")
        scenarios = sorted(data["scenario"].dropna().unique().tolist())
        chart_scenario = st.selectbox(
            "Show scenario", scenarios,
            index=scenarios.index(selected_scenario) if selected_scenario in scenarios else 0,
            key="display_scenario",
        )
        current = data[data["scenario"] == chart_scenario].copy()
        selected_metric = st.selectbox(
            "Chart metric", list(METRICS), format_func=lambda key: METRICS[key], key="chart_metric"
        )
        st.bar_chart(current, x="strategy", y=selected_metric, color="strategy")

        display_columns = [
            "strategy", "scenario", "run", "seed", "completed_tasks",
            "avg_completion_ms", "deadline_satisfaction_pct",
        ]
        display_columns = [column for column in display_columns if column in current.columns]
        st.dataframe(current[display_columns].sort_values(["run", "strategy"], ascending=False),
                     width="stretch", hide_index=True)

        if DECISIONS_FILE.exists():
            decisions = pd.read_csv(DECISIONS_FILE)
            decisions = decisions[(decisions["scenario"] == chart_scenario)]
            with st.expander("Placement decision audit"):
                st.dataframe(decisions, width="stretch", hide_index=True)
else:
    st.info("No UI runs yet. Choose a scenario and press Run simulation to begin.")

if st.session_state.get("last_run_log"):
    with st.expander("Latest simulator output"):
        st.code(st.session_state["last_run_log"], language="text")

st.caption(f"Updated {datetime.now().strftime('%Y-%m-%d %H:%M:%S')} · Local results: {RESULTS_DIR.relative_to(ROOT)}")
