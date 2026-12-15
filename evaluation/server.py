"""Standalone local HTTP server and API for the AI-Fog French web frontend."""
from __future__ import annotations

import argparse
import json
import math
import os
import re
import subprocess
import time
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any
from urllib.parse import parse_qs, urlparse

import pandas as pd
from dotenv import load_dotenv


ROOT = Path(__file__).resolve().parents[1]
load_dotenv(ROOT / ".env", override=False)

WEB_DIR = Path(__file__).resolve().parent / "web"
SCRIPTS_DIR = ROOT / "scripts"
BUILD_SCRIPT = SCRIPTS_DIR / "build.ps1"
RUN_SCRIPT = SCRIPTS_DIR / "run.ps1"
BUILD_DIR = ROOT / "build" / "classes"
RESULTS_DIR = ROOT / "results" / "ui-web"

DEFAULT_GLOBAL_PROMPT = (
    "The objective is the lowest total estimated end-to-end completion time across all tasks; "
    "compare the option totals and choose the minimum. Do not optimize a single task in isolation."
)
DEFAULT_PER_TASK_PROMPT = (
    "Respect the task deadline and security requirements; lower estimated completion time is preferable."
)

PROMPT_PRESETS = [
    {
        "id": "aligned",
        "label": "Complétion minimale (défaut aligné)",
        "global_prompt": DEFAULT_GLOBAL_PROMPT,
        "per_task_prompt": DEFAULT_PER_TASK_PROMPT,
    },
    {
        "id": "risk_averse",
        "label": "Éviter les nœuds à haut risque de panne (failure_risk >= 50 %)",
        "global_prompt": (
            "Avoid placing tasks on any node with failure_risk >= 0.50 whenever an alternative feasible "
            "option exists; among low-risk options, choose the lowest total estimated end-to-end completion time."
        ),
        "per_task_prompt": (
            "Respect deadline and security requirements, and avoid nodes with failure_risk >= 0.50 "
            "whenever a lower-risk feasible node is available; otherwise prefer lower estimated completion time."
        ),
    },
]

SCENARIOS = [
    {
        "id": "baseline",
        "label": "baseline (nominale)",
        "description": "Conditions nominales sur les 4 nœuds (cloud, fog-a, fog-b, fog-c).",
    },
    {
        "id": "high-risk-b",
        "label": "high-risk-b (panne probable sur fog-b)",
        "description": "fog-b reste disponible mais expose un risque de panne prédit de 82 % (failure_risk = 0.82).",
    },
    {
        "id": "congested",
        "label": "congested (congestion sur fog-b)",
        "description": "Dégradation de la liaison montante de fog-b à t = 60 s et 80 s ; risque fog-b à 38 %.",
    },
    {
        "id": "untrusted-b",
        "label": "untrusted-b (fog-b non fiable)",
        "description": "fog-b est exclu des tâches sensibles (data) par le filtre de confiance.",
    },
    {
        "id": "fog-a-down",
        "label": "fog-a-down (fog-a indisponible)",
        "description": "fog-a est marqué hors ligne (available = false) ; le trafic se reporte vers fog-c, fog-b ou cloud.",
    },
    {
        "id": "scarce",
        "label": "scarce (ressources Fog réduites)",
        "description": "Capacités CPU/RAM réduites sur fog-a, fog-b et fog-c.",
    },
    {
        "id": "high-latency",
        "label": "high-latency (latence WAN ×3)",
        "description": "Latences montantes triplées sur les nœuds Fog et forte congestion sur fog-b.",
    },
    {
        "id": "high-load",
        "label": "high-load (fréquence ×2)",
        "description": "Intervalles d'arrivée capteurs divisés par 2 (charge doublée).",
    },
    {
        "id": "no-feasible",
        "label": "no-feasible (aucun nœud valide)",
        "description": "Tous les nœuds sont indisponibles pour vérifier le report explicite (defer).",
    },
]

STRATEGIES = [
    {
        "id": "cloud",
        "label": "Cloud uniquement",
        "scope": "Par module",
        "requires_key": False,
        "summary": "Envoie toutes les classes de tâches vers le cloud si le filtre dur l'autorise.",
    },
    {
        "id": "heuristic",
        "label": "Heuristique gloutonne",
        "scope": "Par module",
        "requires_key": False,
        "summary": "Place chaque module séquentiellement sur le nœud au plus faible temps estimé.",
    },
    {
        "id": "local-search",
        "label": "Recherche locale",
        "scope": "Globale",
        "requires_key": False,
        "summary": "Part de l'heuristique puis améliore le plan par déplacements et échanges par paires.",
    },
    {
        "id": "oracle",
        "label": "Oracle exhaustif",
        "scope": "Globale",
        "requires_key": False,
        "summary": "Énumère tous les plans complets valides et choisit le minimum mathématique de latence estimée.",
    },
    {
        "id": "ai",
        "label": "IA par tâche (Gemini)",
        "scope": "Par module",
        "requires_key": True,
        "summary": "Interroge Gemini via /v1/decision pour chaque classe de tâche avec les candidats filtrés.",
    },
    {
        "id": "ai-global",
        "label": "IA globale (Gemini)",
        "scope": "Globale",
        "requires_key": True,
        "summary": "Soumet les plans complets valides via /v1/plan en un seul appel Gemini.",
    },
]

STATIC_FILES = {
    "/": ("index.html", "text/html; charset=utf-8"),
    "/index.html": ("index.html", "text/html; charset=utf-8"),
    "/styles.css": ("styles.css", "text/css; charset=utf-8"),
    "/app.js": ("app.js", "application/javascript; charset=utf-8"),
}


def nodes_for_scenario(scenario: str) -> list[dict[str, Any]]:
    """Mirror exact node specs and risk profiles from AiFogSimulation & TaskPlacementPolicy."""
    scarce = scenario == "scarce"
    latency_scale = 3.0 if scenario == "high-latency" else 1.0
    no_feasible = scenario == "no-feasible"

    def risk(node_id: str) -> float:
        if no_feasible:
            return 1.0
        if node_id == "cloud":
            return 0.01
        if node_id == "fog-a":
            if scenario == "fog-a-down":
                return 1.0
            return 0.12 if scarce else 0.04
        if node_id == "fog-b":
            if scenario == "high-risk-b":
                return 0.82
            if scenario == "untrusted-b":
                return 0.45
            if scenario in ("congested", "high-latency"):
                return 0.38
            return 0.07
        if node_id == "fog-c":
            if scarce:
                return 0.10
            return 0.08 if scenario == "high-latency" else 0.03
        return 0.05

    return [
        {
            "id": "cloud",
            "label": "Cloud Datacenter",
            "mips": 12000,
            "ram_mb": 16384,
            "uplink_bps": 1000000,
            "latency_ms": 0.0,
            "trusted": True,
            "available": not no_feasible,
            "failure_risk": risk("cloud"),
        },
        {
            "id": "fog-a",
            "label": "Fog Node A",
            "mips": 600 if scarce else 2500,
            "ram_mb": 512 if scarce else 2048,
            "uplink_bps": 100000,
            "latency_ms": round(20.0 * latency_scale, 1),
            "trusted": True,
            "available": (not no_feasible) and (scenario != "fog-a-down"),
            "failure_risk": risk("fog-a"),
        },
        {
            "id": "fog-b",
            "label": "Fog Node B",
            "mips": 800 if scarce else 1800,
            "ram_mb": 512 if scarce else 1536,
            "uplink_bps": 60000,
            "latency_ms": round(60.0 * latency_scale, 1),
            "trusted": scenario != "untrusted-b",
            "available": not no_feasible,
            "failure_risk": risk("fog-b"),
        },
        {
            "id": "fog-c",
            "label": "Fog Node C",
            "mips": 700 if scarce else 2000,
            "ram_mb": 512 if scarce else 1536,
            "uplink_bps": 80000,
            "latency_ms": round(35.0 * latency_scale, 1),
            "trusted": True,
            "available": not no_feasible,
            "failure_risk": risk("fog-c"),
        },
    ]


def tasks_for_scenario(scenario: str) -> list[dict[str, Any]]:
    scale = 0.5 if scenario == "high-load" else 1.0
    return [
        {"id": "small", "source": "fog-c", "mips": 300, "ram_mb": 256, "bytes": 2048, "deadline_ms": 2000, "sensitive": False, "period_s": 5.0 * scale},
        {"id": "compute", "source": "fog-b", "mips": 1500, "ram_mb": 768, "bytes": 4096, "deadline_ms": 30000, "sensitive": False, "period_s": 7.0 * scale},
        {"id": "deadline", "source": "fog-a", "mips": 500, "ram_mb": 256, "bytes": 1024, "deadline_ms": 1500, "sensitive": False, "period_s": 3.0 * scale},
        {"id": "data", "source": "fog-b", "mips": 600, "ram_mb": 512, "bytes": 200000, "deadline_ms": 7000, "sensitive": True, "period_s": 9.0 * scale},
    ]


def is_build_current() -> bool:
    sim_class = BUILD_DIR / "edu" / "ai_fog" / "simulation" / "AiFogSimulation.class"
    if not sim_class.exists():
        return False
    latest_java = max(
        (p.stat().st_mtime for p in (ROOT / "src" / "main" / "java").rglob("*.java")),
        default=0.0,
    )
    return sim_class.stat().st_mtime >= latest_java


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
    return result.returncode == 0, result.stdout


def clean_records(df: pd.DataFrame) -> list[dict[str, Any]]:
    rows = df.to_dict(orient="records")
    for row in rows:
        for key, value in list(row.items()):
            if isinstance(value, float) and (math.isnan(value) or math.isinf(value)):
                row[key] = None
    return rows


def read_results(scenario_filter: str | None = None) -> dict[str, Any]:
    metrics_path = RESULTS_DIR / "metrics.csv"
    decisions_path = RESULTS_DIR / "decisions.csv"
    metrics: list[dict[str, Any]] = []
    decisions: list[dict[str, Any]] = []
    if metrics_path.exists():
        df = pd.read_csv(metrics_path)
        if scenario_filter:
            df = df[df["scenario"] == scenario_filter]
        metrics = clean_records(df)
    if decisions_path.exists():
        ddf = pd.read_csv(decisions_path)
        if scenario_filter:
            ddf = ddf[ddf["scenario"] == scenario_filter]
        decisions = clean_records(ddf)
    return {"metrics": metrics, "decisions": decisions}


def summarize_sim_line(line: str) -> str | None:
    stripped = line.strip()
    if not stripped:
        return None
    if stripped.startswith("Started local mTLS gateway"):
        return "Passerelle mTLS locale démarrée."
    if stripped.startswith("Secure gateway JVM process"):
        return "Passerelle mTLS prête à recevoir les requêtes."
    if stripped.startswith("Stopped local mTLS gateway"):
        return "Passerelle mTLS arrêtée et port refermé."
    m_dec = re.match(r"^DECISION\s+task=(\S+)\s+selected=(\S+)\s+model=(\S+)\s+valid=(\S+)\s+response_ms=([\d.]+)", stripped)
    if m_dec:
        task, node, model, valid, ms = m_dec.groups()
        suffix = f" ({ms} ms)" if float(ms) > 0 else ""
        return f"Placement {task} -> {node} [{model}]{suffix}"
    m_run = re.match(r"^RUN\s+strategy=(\S+)\s+scenario=(\S+).*api=(\S+)", stripped)
    if m_run:
        strat, scen, api = m_run.groups()
        return f"Démarrage simulation {strat} / {scen} (API : {api})"
    m_net = re.match(r"^NETWORK\s+time_s=([\d.]+)\s+node=(\S+)\s+latency_ms=([\d.]+)\s+uplink_Bps=([\d.]+)", stripped)
    if m_net:
        t, node, lat, bw = m_net.groups()
        return f"Réseau à t={float(t):.0f} s : {node} latence {lat} ms, débit {int(float(bw)):,} o/s".replace(",", " ")
    m_done = re.match(r"^DONE\s+strategy=(\S+).*sim_clock_s=([\d.]+)", stripped)
    if m_done:
        strat, clock = m_done.groups()
        return f"Simulation {strat} terminée à {float(clock):.0f} s simulées."
    if stripped.startswith("ERROR:"):
        return stripped
    return None


def build_run_command(strategy: str, scenario: str, run_id: int, seed: int, system_prompt: str) -> list[str]:
    RESULTS_DIR.mkdir(parents=True, exist_ok=True)
    cmd = [
        "powershell.exe",
        "-NoProfile",
        "-ExecutionPolicy",
        "Bypass",
        "-File",
        str(RUN_SCRIPT),
        "-Strategy",
        strategy,
        "-Scenario",
        scenario,
        "-Run",
        str(run_id),
        "-Seed",
        str(seed),
        "-OutputDirectory",
        str(RESULTS_DIR),
        "-SkipBuild",
    ]
    if system_prompt and strategy in ("ai", "ai-global"):
        cmd.extend(["-SystemPrompt", system_prompt])
    return cmd


def run_strategy(strategy: str, scenario: str, run_id: int, seed: int, system_prompt: str) -> tuple[bool, str]:
    cmd = build_run_command(strategy, scenario, run_id, seed, system_prompt)
    result = subprocess.run(
        cmd,
        cwd=ROOT,
        text=True,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        timeout=300,
        check=False,
        env=os.environ.copy(),
    )
    return result.returncode == 0, result.stdout


def stream_strategy(strategy: str, scenario: str, run_id: int, seed: int, system_prompt: str):
    cmd = build_run_command(strategy, scenario, run_id, seed, system_prompt)
    proc = subprocess.Popen(
        cmd,
        cwd=ROOT,
        text=True,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        bufsize=1,
        env=os.environ.copy(),
    )
    lines: list[str] = []
    assert proc.stdout is not None
    for raw_line in proc.stdout:
        line = raw_line.rstrip("\r\n")
        lines.append(line)
        yield ("line", line)
    rc = proc.wait(timeout=300)
    yield ("done", (rc == 0, "\n".join(lines)))


class AiFogHandler(BaseHTTPRequestHandler):
    server_version = "AiFogLab/1.0"

    def log_message(self, format: str, *args: Any) -> None:
        return

    def _send_bytes(self, status: int, content_type: str, body: bytes, extra_headers: dict[str, str] | None = None) -> None:
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("X-Content-Type-Options", "nosniff")
        if extra_headers:
            for key, value in extra_headers.items():
                self.send_header(key, value)
        self.end_headers()
        self.wfile.write(body)

    def _send_json(self, status: int, payload: Any) -> None:
        self._send_bytes(status, "application/json; charset=utf-8", json.dumps(payload, ensure_ascii=False).encode("utf-8"))

    def _read_json(self) -> dict[str, Any]:
        length_header = self.headers.get("Content-Length", "0")
        try:
            length = int(length_header)
        except ValueError:
            raise ValueError("En-tête Content-Length invalide.")
        if length <= 0 or length > 64 * 1024:
            raise ValueError("Corps de requête vide ou trop volumineux.")
        raw = self.rfile.read(length)
        data = json.loads(raw.decode("utf-8"))
        if not isinstance(data, dict):
            raise ValueError("Objet JSON attendu.")
        return data

    def do_GET(self) -> None:
        parsed = urlparse(self.path)
        path = parsed.path

        if path in STATIC_FILES:
            filename, content_type = STATIC_FILES[path]
            file_path = WEB_DIR / filename
            if not file_path.exists():
                self._send_json(HTTPStatus.NOT_FOUND, {"error": f"Ressource manquante: {filename}"})
                return
            self._send_bytes(HTTPStatus.OK, content_type, file_path.read_bytes())
            return

        if path == "/api/status":
            query = parse_qs(parsed.query)
            scenario = query.get("scenario", ["baseline"])[0]
            if scenario not in {s["id"] for s in SCENARIOS}:
                scenario = "baseline"
            self._send_json(
                HTTPStatus.OK,
                {
                    "build_current": is_build_current(),
                    "gemini_configured": bool(os.environ.get("GEMINI_API_KEY", "").strip()),
                    "scenarios": SCENARIOS,
                    "strategies": STRATEGIES,
                    "nodes": nodes_for_scenario(scenario),
                    "tasks": tasks_for_scenario(scenario),
                    "default_prompts": {
                        "ai-global": DEFAULT_GLOBAL_PROMPT,
                        "ai": DEFAULT_PER_TASK_PROMPT,
                    },
                    "prompt_presets": PROMPT_PRESETS,
                },
            )
            return

        if path == "/api/results":
            query = parse_qs(parsed.query)
            scenario = query.get("scenario", [""])[0] or None
            self._send_json(HTTPStatus.OK, read_results(scenario))
            return

        if path == "/api/export":
            metrics_path = RESULTS_DIR / "metrics.csv"
            if not metrics_path.exists():
                self._send_json(HTTPStatus.NOT_FOUND, {"error": "Aucun fichier metrics.csv disponible."})
                return
            self._send_bytes(
                HTTPStatus.OK,
                "text/csv; charset=utf-8",
                metrics_path.read_bytes(),
                {"Content-Disposition": 'attachment; filename="ai-fog-metrics.csv"'},
            )
            return

        self._send_json(HTTPStatus.NOT_FOUND, {"error": "Point de terminaison introuvable."})

    def do_POST(self) -> None:
        parsed = urlparse(self.path)
        path = parsed.path

        if path == "/api/build":
            ok, output = build_project()
            self._send_json(
                HTTPStatus.OK if ok else HTTPStatus.INTERNAL_SERVER_ERROR,
                {"ok": ok, "output": output, "build_current": is_build_current()},
            )
            return

        if path == "/api/results/clear":
            for name in ("metrics.csv", "decisions.csv", "network_conditions.csv", "security-audit.csv"):
                target = RESULTS_DIR / name
                if target.exists():
                    target.unlink()
            self._send_json(HTTPStatus.OK, {"ok": True})
            return

        if path in ("/api/run", "/api/run/stream"):
            try:
                body = self._read_json()
                params = self._validate_run_params(body)
            except ValueError as exc:
                self._send_json(HTTPStatus.BAD_REQUEST, {"ok": False, "error": str(exc)})
                return

            if path == "/api/run/stream":
                self._handle_run_stream(*params)
            else:
                self._handle_run_sync(*params)
            return

        self._send_json(HTTPStatus.NOT_FOUND, {"error": "Point de terminaison introuvable."})

    def _validate_run_params(self, body: dict[str, Any]) -> tuple[str, list[str], int, int, str]:
        scenario = str(body.get("scenario", "baseline")).strip()
        if scenario not in {s["id"] for s in SCENARIOS}:
            raise ValueError(f"Scénario inconnu : {scenario}")

        raw_strategies = body.get("strategies")
        valid_strategies = {s["id"] for s in STRATEGIES}
        if not isinstance(raw_strategies, list) or not raw_strategies:
            raise ValueError("Sélectionnez au moins une stratégie.")
        strategies = [str(item) for item in raw_strategies]
        if any(item not in valid_strategies for item in strategies):
            raise ValueError("Stratégie non reconnue.")

        try:
            run_id = int(body.get("run_id", 1))
            seed = int(body.get("seed", 42))
        except (TypeError, ValueError):
            raise ValueError("run_id et seed doivent être des entiers.")
        if run_id < 1 or seed < 0:
            raise ValueError("run_id >= 1 et seed >= 0 requis.")

        system_prompt = str(body.get("system_prompt") or "").strip()
        if len(system_prompt) > 2000:
            raise ValueError("Le prompt système est limité à 2000 caractères.")
        return scenario, strategies, run_id, seed, system_prompt

    def _handle_run_sync(self, scenario: str, strategies: list[str], run_id: int, seed: int, system_prompt: str) -> None:
        if not is_build_current():
            built, build_output = build_project()
            if not built:
                self._send_json(
                    HTTPStatus.INTERNAL_SERVER_ERROR,
                    {
                        "ok": False,
                        "error": "La compilation Java a échoué avant l'exécution.",
                        "logs": build_output,
                    },
                )
                return

        logs: list[str] = []
        completed: list[str] = []
        for strategy in strategies:
            ok, output = run_strategy(strategy, scenario, run_id, seed, system_prompt)
            logs.append(f"=== {strategy} ({scenario}) ===\n{output.strip()}")
            if not ok:
                self._send_json(
                    HTTPStatus.INTERNAL_SERVER_ERROR,
                    {
                        "ok": False,
                        "error": f"Échec de la stratégie « {strategy} ». Consultez le journal ci-dessous.",
                        "failed_strategy": strategy,
                        "completed_strategies": completed,
                        "logs": "\n\n".join(logs),
                        "results": read_results(scenario),
                    },
                )
                return
            completed.append(strategy)

        self._send_json(
            HTTPStatus.OK,
            {
                "ok": True,
                "completed_strategies": completed,
                "logs": "\n\n".join(logs),
                "results": read_results(scenario),
            },
        )

    def _send_ndjson(self, event: dict[str, Any]) -> None:
        line = (json.dumps(event, ensure_ascii=False) + "\n").encode("utf-8")
        self.wfile.write(line)
        self.wfile.flush()

    def _handle_run_stream(self, scenario: str, strategies: list[str], run_id: int, seed: int, system_prompt: str) -> None:
        self.send_response(HTTPStatus.OK)
        self.send_header("Content-Type", "application/x-ndjson; charset=utf-8")
        self.send_header("Cache-Control", "no-store")
        self.send_header("X-Content-Type-Options", "nosniff")
        self.send_header("Connection", "close")
        self.end_headers()
        self.close_connection = True

        logs: list[str] = []
        completed: list[str] = []

        if not is_build_current():
            self._send_ndjson({"type": "build_start", "message": "Compilation des sources Java iFogSim2..."})
            built, build_output = build_project()
            self._send_ndjson({"type": "build_done", "ok": built})
            if not built:
                self._send_ndjson({
                    "type": "error",
                    "error": "La compilation Java a échoué avant l'exécution.",
                    "logs": build_output,
                })
                return

        total = len(strategies)
        for index, strategy in enumerate(strategies):
            started = time.monotonic()
            self._send_ndjson({
                "type": "strategy_start",
                "index": index,
                "total": total,
                "strategy": strategy,
                "scenario": scenario,
            })
            ok = False
            output = ""
            for kind, payload in stream_strategy(strategy, scenario, run_id, seed, system_prompt):
                if kind == "line":
                    summary = summarize_sim_line(payload)
                    if summary:
                        self._send_ndjson({
                            "type": "log",
                            "strategy": strategy,
                            "summary": summary,
                            "line": payload,
                        })
                elif kind == "done":
                    ok, output = payload

            elapsed_ms = round((time.monotonic() - started) * 1000.0, 1)
            logs.append(f"=== {strategy} ({scenario}) ===\n{output.strip()}")
            if not ok:
                self._send_ndjson({
                    "type": "strategy_done",
                    "index": index,
                    "total": total,
                    "strategy": strategy,
                    "ok": False,
                    "elapsed_ms": elapsed_ms,
                    "results": read_results(scenario),
                })
                self._send_ndjson({
                    "type": "error",
                    "error": f"Échec de la stratégie « {strategy} ». Consultez le journal ci-dessous.",
                    "failed_strategy": strategy,
                    "completed_strategies": completed,
                    "logs": "\n\n".join(logs),
                    "results": read_results(scenario),
                })
                return

            completed.append(strategy)
            self._send_ndjson({
                "type": "strategy_done",
                "index": index,
                "total": total,
                "strategy": strategy,
                "ok": True,
                "elapsed_ms": elapsed_ms,
                "results": read_results(scenario),
            })

        self._send_ndjson({
            "type": "complete",
            "ok": True,
            "completed_strategies": completed,
            "logs": "\n\n".join(logs),
            "results": read_results(scenario),
        })


def main() -> None:
    parser = argparse.ArgumentParser(description="Serveur web local AI-Fog (interface française)")
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=int(os.environ.get("AI_FOG_WEB_PORT", "8080")))
    args = parser.parse_args()
    server = ThreadingHTTPServer((args.host, args.port), AiFogHandler)
    print(f"AI-Fog Web UI disponible sur http://{args.host}:{args.port}")
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()


if __name__ == "__main__":
    main()
