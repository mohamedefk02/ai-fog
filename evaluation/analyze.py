"""Summarize AI-Fog CSV results and produce strategy comparison charts."""
from __future__ import annotations

import argparse
from pathlib import Path

import pandas as pd
import matplotlib

matplotlib.use("Agg")
import matplotlib.pyplot as plt


METRICS = {
    "avg_completion_ms": ("Average completion time (ms)", "lower"),
    "network_monitor_units_per_s": ("Network usage (iFogSim monitor units/s)", "lower"),
    "deadline_satisfaction_pct": ("Deadline satisfaction (%)", "higher"),
    "avg_cpu_utilization": ("Mean host CPU utilization over sampled run", "context"),
    "avg_ram_utilization": ("Mean host RAM utilization over sampled run", "context"),
    "decision_overhead_ms": ("Mean decision response time (ms)", "lower"),
    "end_to_end_avg_ms": ("Completion + mean decision overhead (ms)", "lower"),
}


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--input", type=Path, default=Path("results/experiment"))
    parser.add_argument("--output", type=Path, default=Path("results/experiment/analysis"))
    args = parser.parse_args()
    metrics_file = args.input / "metrics.csv"
    if not metrics_file.exists():
        raise SystemExit(f"Missing {metrics_file}; run scripts/run-experiments.ps1 first")
    df = pd.read_csv(metrics_file)
    if df.empty:
        raise SystemExit("metrics.csv contains no simulation rows")
    args.output.mkdir(parents=True, exist_ok=True)
    summaries = df.groupby(["scenario", "strategy"], as_index=False).agg(
        {name: ["mean", "std", "count"] for name in METRICS}
    )
    summaries.to_csv(args.output / "summary.csv", index=False)

    for metric, (label, _) in METRICS.items():
        fig, ax = plt.subplots(figsize=(9, 5))
        df.boxplot(column=metric, by=["scenario", "strategy"], ax=ax, rot=35, grid=False)
        fig.suptitle("")
        ax.set_title(f"AI-Fog strategy comparison: {label}")
        ax.set_xlabel("Scenario / strategy")
        ax.set_ylabel(label)
        fig.tight_layout()
        fig.savefig(args.output / f"{metric}.png", dpi=160)
        plt.close(fig)

    decisions_file = args.input / "decisions.csv"
    if decisions_file.exists():
        decisions = pd.read_csv(decisions_file)
        ai = decisions[decisions["strategy"].isin(["ai", "ai-global"])]
        if not ai.empty:
            audit = ai.groupby(["scenario", "strategy", "model"], as_index=False).agg(
                decisions=("task", "count"),
                invalid_responses=("response_valid", lambda s: int((~s.astype(bool)).sum())),
                mean_response_ms=("response_ms", "mean"),
            )
            audit.to_csv(args.output / "ai_decision_audit.csv", index=False)

    # Placement summaries make it obvious when two strategies diverge.
    if "placed_modules" in df.columns:
        df.groupby(["scenario", "strategy"], as_index=False).agg(
            runs=("run", "count"),
            distinct_placements=("placed_modules", "nunique"),
        ).to_csv(args.output / "placement_summary.csv", index=False)
    print(f"Wrote summary and charts to {args.output.resolve()}")


if __name__ == "__main__":
    main()
