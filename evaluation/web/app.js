"use strict";

const STRATEGY_ORDER = ["cloud", "heuristic", "ai", "local-search", "oracle", "ai-global"];
const STRATEGY_LABELS = {
  cloud: "Cloud",
  heuristic: "Heuristique",
  ai: "IA par tâche",
  "local-search": "Rech. locale",
  oracle: "Oracle",
  "ai-global": "IA globale",
};
const TASK_ORDER = ["small", "compute", "deadline", "data"];
const DEFAULT_SEED = 42;

const state = {
  status: null,
  selectedKind: "node",
  selectedId: "fog-b",
  archScenario: "high-risk-b",
  runScenario: "baseline",
  dataset: "ui-web",
  filterScenario: "",
  presets: [],
  promptPreview: null,
  previewMode: "global",
  previewTask: "small",
  timerHandle: null,
};

const els = {
  themeToggle: document.getElementById("theme-toggle"),
  buildStatus: document.getElementById("build-status"),
  geminiStatus: document.getElementById("gemini-status"),
  archScenarioSelect: document.getElementById("arch-scenario-select"),
  topologyCanvas: document.getElementById("topology-canvas"),
  topologySvg: document.getElementById("topology-svg"),
  orchestratorBox: document.getElementById("orchestrator-box"),
  gatewayBox: document.getElementById("gateway-box"),
  targetsRow: document.getElementById("targets-row"),
  clientsRow: document.getElementById("clients-row"),
  nodeInspector: document.getElementById("node-inspector"),
  scenarioSelect: document.getElementById("scenario-select"),
  scenarioHelp: document.getElementById("scenario-help"),
  runInput: document.getElementById("run-input"),
  strategyList: document.getElementById("strategy-list"),
  selectPerTaskBtn: document.getElementById("select-per-task-btn"),
  selectGlobalBtn: document.getElementById("select-global-btn"),
  selectAllBtn: document.getElementById("select-all-btn"),
  presetSelect: document.getElementById("preset-select"),
  resetPromptBtn: document.getElementById("reset-prompt-btn"),
  promptInput: document.getElementById("system-prompt-input"),
  previewModeSelect: document.getElementById("preview-mode-select"),
  previewTaskSelect: document.getElementById("preview-task-select"),
  previewMeta: document.getElementById("preview-meta"),
  promptPayloadPre: document.getElementById("prompt-payload-pre"),
  runForm: document.getElementById("run-form"),
  runBtn: document.getElementById("run-btn"),
  buildBtn: document.getElementById("build-btn"),
  formFeedback: document.getElementById("form-feedback"),
  runProgressText: document.getElementById("run-progress-text"),
  liveFeedbackPanel: document.getElementById("live-feedback-panel"),
  liveStatusTitle: document.getElementById("live-status-title"),
  liveMeta: document.getElementById("live-meta"),
  liveProgressBar: document.getElementById("live-progress-bar"),
  liveStrategySteps: document.getElementById("live-strategy-steps"),
  resultsTakeaway: document.getElementById("results-takeaway"),
  datasetSelect: document.getElementById("dataset-select"),
  filterScenarioSelect: document.getElementById("filter-scenario-select"),
  exportCsvLink: document.getElementById("export-csv-link"),
  clearResultsBtn: document.getElementById("clear-results-btn"),
  resultsLoading: document.getElementById("results-loading"),
  resultsLoadingDetail: document.getElementById("results-loading-detail"),
  resultsError: document.getElementById("results-error"),
  resultsErrorDetail: document.getElementById("results-error-detail"),
  resultsEmpty: document.getElementById("results-empty"),
  resultsContent: document.getElementById("results-content"),
  resultsNotice: document.getElementById("results-notice"),
  chartCompletion: document.getElementById("chart-completion"),
  chartE2E: document.getElementById("chart-e2e"),
  chartDeadline: document.getElementById("chart-deadline"),
  chartNetwork: document.getElementById("chart-network"),
  metricsTbody: document.getElementById("metrics-tbody"),
  logsDisclosure: document.getElementById("logs-disclosure"),
  runLogsPre: document.getElementById("run-logs-pre"),
};

function strategyLabel(id) {
  return STRATEGY_LABELS[id] || id;
}

function strategyOrder(id) {
  const idx = STRATEGY_ORDER.indexOf(id);
  return idx === -1 ? 99 : idx;
}

function toneForStrategy(id) {
  if (id === "ai-global" || id === "ai") return "is-accent";
  if (id === "local-search" || id === "oracle") return "is-ok";
  return "";
}

function applyTheme(theme) {
  document.documentElement.setAttribute("data-theme", theme);
  const dark = theme === "dark";
  els.themeToggle.setAttribute("aria-pressed", String(dark));
  els.themeToggle.textContent = dark ? "Mode clair" : "Mode sombre";
  try { localStorage.setItem("ai-fog-theme", theme); } catch (_) { /* ignore */ }
}

function initTheme() {
  let saved = "light";
  try {
    const stored = localStorage.getItem("ai-fog-theme");
    if (stored === "dark" || stored === "light") saved = stored;
  } catch (_) { /* ignore */ }
  applyTheme(saved);
}

function riskClass(risk) {
  if (risk >= 0.5) return "risk-high";
  if (risk >= 0.15) return "risk-mid";
  return "risk-low";
}

function riskMeterClass(risk) {
  if (risk >= 0.5) return "is-high";
  if (risk >= 0.15) return "is-mid";
  return "";
}

function riskText(risk) {
  return `${Math.round(risk * 100)} %`;
}

function showFormError(msg) {
  els.formFeedback.hidden = !msg;
  els.formFeedback.textContent = msg || "";
}

function renderStatusChips(data) {
  els.buildStatus.textContent = data.build_current ? "BUILD OK" : "BUILD REQUIS";
  els.buildStatus.className = `status-chip ${data.build_current ? "is-ok" : "is-warn"}`;
  els.geminiStatus.textContent = data.gemini_configured ? "GEMINI PRÊT" : "SANS CLÉ API";
  els.geminiStatus.className = `status-chip ${data.gemini_configured ? "is-ok" : "is-warn"}`;
}

function renderSelects(data) {
  const fillScenarios = (select, current) => {
    select.replaceChildren();
    data.scenarios.forEach((sc) => {
      const opt = document.createElement("option");
      opt.value = sc.id;
      opt.textContent = sc.label;
      if (sc.id === current) opt.selected = true;
      select.appendChild(opt);
    });
  };
  fillScenarios(els.archScenarioSelect, state.archScenario);
  fillScenarios(els.scenarioSelect, state.runScenario);

  els.datasetSelect.replaceChildren();
  (data.datasets || []).forEach((ds) => {
    const opt = document.createElement("option");
    opt.value = ds.id;
    opt.textContent = ds.label;
    if (ds.id === state.dataset) opt.selected = true;
    els.datasetSelect.appendChild(opt);
  });

  updateScenarioHelp();
}

function renderScenarioFilter(payload) {
  const counts = payload.scenario_counts || {};
  const total = Number(payload.total_runs ?? 0);
  const scenarios = Object.keys(counts).sort();

  if (state.filterScenario && !Object.prototype.hasOwnProperty.call(counts, state.filterScenario)) {
    state.filterScenario = "";
  }

  els.filterScenarioSelect.replaceChildren();
  const all = document.createElement("option");
  all.value = "";
  all.textContent = total > 0 ? `Tous (${total})` : "Tous";
  els.filterScenarioSelect.appendChild(all);

  scenarios.forEach((scId) => {
    const opt = document.createElement("option");
    opt.value = scId;
    opt.textContent = `${scId} (${counts[scId]})`;
    if (scId === state.filterScenario) opt.selected = true;
    els.filterScenarioSelect.appendChild(opt);
  });
}

function updateScenarioHelp() {
  const sc = state.status?.scenarios?.find((s) => s.id === els.scenarioSelect.value);
  els.scenarioHelp.textContent = sc ? sc.description : "";
}

function renderTopology(data) {
  els.clientsRow.replaceChildren();
  data.tasks.forEach((task) => {
    const btn = document.createElement("button");
    btn.type = "button";
    btn.dataset.clientId = task.id;
    btn.className = "client-btn";
    btn.setAttribute("aria-pressed", String(state.selectedKind === "client" && state.selectedId === task.id));

    const head = document.createElement("div");
    head.className = "node-btn-head";
    const name = document.createElement("span");
    name.textContent = task.id;
    head.appendChild(name);
    if (task.sensitive) {
      const pill = document.createElement("span");
      pill.className = "risk-pill risk-mid";
      pill.textContent = "Sensible";
      head.appendChild(pill);
    }

    const meta = document.createElement("span");
    meta.className = "node-btn-meta";
    meta.textContent = `${task.mips} MIPS · ${task.deadline_ms} ms`;

    btn.append(head, meta);
    btn.addEventListener("click", () => {
      state.selectedKind = "client";
      state.selectedId = task.id;
      renderTopology(state.status);
    });
    els.clientsRow.appendChild(btn);
  });

  els.targetsRow.replaceChildren();
  const order = ["fog-a", "fog-b", "fog-c", "cloud"];
  [...data.nodes]
    .sort((a, b) => order.indexOf(a.id) - order.indexOf(b.id))
    .forEach((node) => {
      const btn = document.createElement("button");
      btn.type = "button";
      btn.dataset.nodeId = node.id;
      btn.className = `node-btn${node.available ? "" : " is-offline"}`;
      btn.setAttribute("aria-pressed", String(state.selectedKind === "node" && state.selectedId === node.id));

      const head = document.createElement("div");
      head.className = "node-btn-head";
      const name = document.createElement("span");
      name.textContent = node.id;
      const pill = document.createElement("span");
      pill.className = `risk-pill ${riskClass(node.failure_risk)}`;
      pill.textContent = riskText(node.failure_risk);
      head.append(name, pill);

      const meta = document.createElement("span");
      meta.className = "node-btn-meta";
      const status = node.available ? (node.trusted ? "OK" : "Non fiable") : "Hors ligne";
      meta.textContent = `${node.mips} MIPS · ${status}`;

      const meter = document.createElement("div");
      meter.className = "mini-meter";
      meter.title = `Risque de panne : ${riskText(node.failure_risk)}`;
      const fill = document.createElement("div");
      fill.className = `mini-meter-fill ${riskMeterClass(node.failure_risk)}`.trim();
      fill.style.width = `${Math.max(4, Math.round(node.failure_risk * 100))}%`;
      meter.appendChild(fill);

      btn.append(head, meta, meter);
      btn.addEventListener("click", () => {
        state.selectedKind = "node";
        state.selectedId = node.id;
        renderTopology(state.status);
      });
      els.targetsRow.appendChild(btn);
    });

  renderInspector(data);
  requestAnimationFrame(drawTopologyLinks);
}

function renderInspector(data) {
  els.nodeInspector.replaceChildren();
  const h2 = document.createElement("h2");
  const dl = document.createElement("dl");
  dl.className = "inspector-list";
  let rows = [];

  if (state.selectedKind === "client") {
    const task = data.tasks.find((t) => t.id === state.selectedId);
    if (task) {
      h2.textContent = `Fiche tâche : ${task.id}`;
      rows = [
        ["Passerelle", task.source],
        ["CPU requis", `${task.mips} MIPS`],
        ["RAM requise", `${task.ram_mb} Mo`],
        ["Données", `${(task.bytes / 1024).toFixed(1)} ko`],
        ["Délai max", `${task.deadline_ms} ms`],
        ["Sensible", task.sensitive ? "Oui (nœud fiable requis)" : "Non"],
      ];
    }
  }

  if (rows.length === 0) {
    const node = data.nodes.find((n) => n.id === state.selectedId) || data.nodes[0];
    if (node) {
      state.selectedKind = "node";
      state.selectedId = node.id;
      h2.textContent = `Fiche nœud : ${node.id}`;
      rows = [
        ["CPU total", `${node.mips} MIPS`],
        ["RAM totale", `${node.ram_mb} Mo`],
        ["Latence montante", `${node.latency_ms} ms`],
        ["Bande passante", `${Math.round(node.uplink_bps / 1000)} ko/s`],
        ["Disponible", node.available ? "Oui" : "Non"],
        ["Confiance", node.trusted ? "Fiable" : "Non fiable"],
        ["Risque de panne", riskText(node.failure_risk)],
      ];
    }
  }

  rows.forEach(([k, v]) => {
    const row = document.createElement("div");
    row.className = "inspector-row";
    const dt = document.createElement("dt");
    dt.textContent = k;
    const dd = document.createElement("dd");
    dd.textContent = v;
    row.append(dt, dd);
    dl.appendChild(row);
  });
  els.nodeInspector.append(h2, dl);
}

function drawTopologyLinks() {
  const svg = els.topologySvg;
  const canvas = els.topologyCanvas;
  if (!svg || !canvas || !state.status) return;
  svg.replaceChildren();

  const rect = canvas.getBoundingClientRect();
  if (rect.width === 0 || rect.height === 0 || window.innerWidth <= 960) return;
  svg.setAttribute("viewBox", `0 0 ${rect.width} ${rect.height}`);

  const ns = "http://www.w3.org/2000/svg";
  const boxOf = (el) => {
    const r = el.getBoundingClientRect();
    return {
      x: r.left - rect.left + r.width / 2,
      top: r.top - rect.top,
      bottom: r.bottom - rect.top,
      left: r.left - rect.left,
      right: r.right - rect.left,
      cy: r.top - rect.top + r.height / 2,
    };
  };
  const addPath = (d, cls) => {
    const p = document.createElementNS(ns, "path");
    p.setAttribute("d", d);
    p.setAttribute("class", cls);
    svg.appendChild(p);
  };

  const orch = boxOf(els.orchestratorBox);
  const gw = boxOf(els.gatewayBox);
  addPath(`M ${orch.right} ${orch.cy} L ${gw.left} ${gw.cy}`, "topo-link-control");

  els.clientsRow.querySelectorAll("[data-client-id]").forEach((el) => {
    const cl = boxOf(el);
    const midY = (cl.bottom + orch.top) / 2;
    addPath(`M ${cl.x} ${cl.bottom} C ${cl.x} ${midY}, ${orch.x} ${midY}, ${orch.x} ${orch.top}`, "topo-link");
  });

  const nodesById = new Map(state.status.nodes.map((n) => [n.id, n]));
  els.targetsRow.querySelectorAll("[data-node-id]").forEach((el) => {
    const node = nodesById.get(el.dataset.nodeId);
    const tg = boxOf(el);
    const midY = (orch.bottom + tg.top) / 2;
    const degraded = (state.archScenario === "congested" || state.archScenario === "high-latency")
      && node?.id === "fog-b";
    const cls = node && !node.available
      ? "topo-link-offline"
      : degraded ? "topo-link-degraded" : "topo-link";
    addPath(`M ${orch.x} ${orch.bottom} C ${orch.x} ${midY}, ${tg.x} ${midY}, ${tg.x} ${tg.top}`, cls);
  });
}

function renderStrategies(strategies, geminiReady) {
  const prev = new Set(Array.from(els.strategyList.querySelectorAll("input:checked")).map((c) => c.value));
  const firstLoad = prev.size === 0;
  els.strategyList.replaceChildren();

  strategies.forEach((st) => {
    const label = document.createElement("label");
    label.className = "strategy-option";
    label.setAttribute("for", `strat-${st.id}`);

    const cb = document.createElement("input");
    cb.type = "checkbox";
    cb.id = `strat-${st.id}`;
    cb.value = st.id;
    cb.checked = firstLoad
      ? (st.id === "local-search" || (geminiReady && st.id === "ai-global") || (!geminiReady && !st.requires_key))
      : prev.has(st.id);

    const wrap = document.createElement("div");
    const title = document.createElement("div");
    title.className = "strategy-title";
    const name = document.createElement("span");
    name.textContent = strategyLabel(st.id);
    title.appendChild(name);

    if (st.requires_key) {
      const badge = document.createElement("span");
      badge.className = `risk-pill ${geminiReady ? "risk-low" : "risk-mid"}`;
      badge.textContent = geminiReady ? "API" : "Clé requise";
      title.appendChild(badge);
    }

    const desc = document.createElement("p");
    desc.className = "strategy-desc";
    desc.textContent = st.summary;
    wrap.append(title, desc);
    label.append(cb, wrap);
    els.strategyList.appendChild(label);
  });
}

function renderPromptPresets(presets) {
  state.presets = presets;
  els.presetSelect.replaceChildren();
  presets.forEach((p) => {
    const opt = document.createElement("option");
    opt.value = p.id;
    opt.textContent = p.label;
    els.presetSelect.appendChild(opt);
  });
  if (!els.promptInput.value && presets.length > 0) {
    els.promptInput.value = presets[0].global_prompt;
  }
  renderPromptPreview();
}

function renderPromptPreview() {
  const data = state.promptPreview;
  if (!data) {
    els.previewMeta.textContent = "Chargement de l'aperçu...";
    els.promptPayloadPre.textContent = "";
    return;
  }

  const custom = els.promptInput.value.trim();
  const defaults = state.status?.default_prompts || {};

  if (state.previewMode === "per_task") {
    els.previewTaskSelect.hidden = false;
    const perTask = data.per_task || [];
    if (els.previewTaskSelect.options.length !== perTask.length) {
      els.previewTaskSelect.replaceChildren();
      perTask.forEach((t) => {
        const opt = document.createElement("option");
        opt.value = t.task_id;
        opt.textContent = `Tâche : ${t.task_id}`;
        if (t.task_id === state.previewTask) opt.selected = true;
        els.previewTaskSelect.appendChild(opt);
      });
    }
    const item = perTask.find((t) => t.task_id === state.previewTask) || perTask[0];
    if (!item) return;
    const policy = custom || defaults.ai || "";
    const payload = {
      model: data.model,
      questions: {
        placement: {
          type: "choice",
          instructions: `Choose exactly one valid action for this task. ${policy}`.trim(),
          criteria: item.criteria,
        },
      },
      input: item.input,
    };
    els.previewMeta.textContent = `Scénario ${data.scenario} · tâche ${item.task_id} (état initial, 1 appel par tâche).`;
    els.promptPayloadPre.textContent = JSON.stringify(payload, null, 2);
    return;
  }

  els.previewTaskSelect.hidden = true;
  const g = data.global;
  const policy = custom || defaults["ai-global"] || "";
  const payload = {
    model: data.model,
    questions: {
      plan: {
        type: "choice",
        instructions:
          "Choose exactly one complete placement option for all tasks. "
          + "Every option already satisfies CPU, RAM, trust, availability, and deadline constraints. "
          + policy,
        criteria: g.criteria,
      },
    },
    input: g.input,
  };
  els.previewMeta.textContent =
    `Scénario ${data.scenario} · ${g.shown_options} / ${g.total_feasible_options} plan(s) complet(s) valide(s) envoyé(s) en 1 appel.`;
  els.promptPayloadPre.textContent = JSON.stringify(payload, null, 2);
}

async function fetchPromptPreview(scenario = state.runScenario) {
  try {
    const res = await fetch(`/api/prompt-preview?scenario=${encodeURIComponent(scenario)}`);
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    state.promptPreview = await res.json();
    renderPromptPreview();
  } catch (err) {
    els.previewMeta.textContent = `Aperçu indisponible : ${err.message}`;
  }
}

function buildRunRecords(metrics, decisions) {
  const buckets = new Map();
  decisions.forEach((d) => {
    const key = `${d.strategy}|${d.scenario}|${d.run ?? ""}|${d.seed ?? ""}`;
    if (!buckets.has(key)) buckets.set(key, []);
    const chunks = buckets.get(key);
    let chunk = chunks[chunks.length - 1];
    if (!chunk || chunk.has(d.task)) {
      chunk = new Map();
      chunks.push(chunk);
    }
    chunk.set(d.task, d.selected_node);
  });

  const cursors = new Map();
  return metrics.map((m) => {
    const key = `${m.strategy}|${m.scenario}|${m.run ?? ""}|${m.seed ?? ""}`;
    const chunks = buckets.get(key) || [];
    const cur = cursors.get(key) || 0;
    const taskMap = chunks[cur] || chunks[chunks.length - 1] || new Map();
    cursors.set(key, cur + 1);
    const assignment = {};
    TASK_ORDER.forEach((t) => {
      if (taskMap.has(t)) assignment[t] = taskMap.get(t);
    });
    const simMs = Number(m.avg_completion_ms ?? 0);
    const apiMs = Number(m.decision_overhead_ms ?? 0);
    const e2eRaw = Number(m.end_to_end_avg_ms);
    const e2eMs = Number.isFinite(e2eRaw) && e2eRaw > 0 ? e2eRaw : simMs + apiMs;
    return {
      ...m,
      _groupKey: `${m.scenario}|${m.seed ?? ""}`,
      _simMs: simMs,
      _apiMs: apiMs,
      _e2eMs: e2eMs,
      _assignment: assignment,
    };
  });
}

function renderBarChart(container, records, valueFn, unit, higherIsBetter = false) {
  container.replaceChildren();
  const grouped = new Map();
  records.forEach((rec) => {
    const val = valueFn(rec);
    if (!Number.isFinite(val)) return;
    if (!grouped.has(rec.strategy)) grouped.set(rec.strategy, []);
    grouped.get(rec.strategy).push(val);
  });

  if (grouped.size === 0) {
    const p = document.createElement("p");
    p.className = "muted";
    p.textContent = "Aucune donnée.";
    container.appendChild(p);
    return;
  }

  const items = Array.from(grouped.entries()).map(([strategy, vals]) => ({
    strategy,
    count: vals.length,
    value: vals.reduce((a, b) => a + b, 0) / vals.length,
  }));
  items.sort((a, b) => higherIsBetter ? b.value - a.value : a.value - b.value);
  const maxVal = Math.max(...items.map((i) => i.value), 1);

  items.forEach((item, idx) => {
    const row = document.createElement("div");
    row.className = "bar-row";

    const line = document.createElement("div");
    line.className = "bar-label";
    const name = document.createElement("span");
    const rank = document.createElement("span");
    rank.className = "bar-rank";
    rank.textContent = `#${idx + 1}`;
    name.append(rank, document.createTextNode(`${strategyLabel(item.strategy)} (n=${item.count})`));
    const num = document.createElement("span");
    num.className = "bar-num";
    num.textContent = `${item.value.toFixed(1)} ${unit}`;
    line.append(name, num);

    const track = document.createElement("div");
    track.className = "bar-track";
    const fill = document.createElement("div");
    fill.className = `bar-fill ${toneForStrategy(item.strategy)}`.trim();
    const pct = item.value <= 0 ? 0 : Math.max(2, Math.min(100, (item.value / maxVal) * 100));
    fill.style.width = `${pct.toFixed(1)}%`;
    track.appendChild(fill);

    row.append(line, track);
    container.appendChild(row);
  });
}

function renderResults(payload) {
  renderScenarioFilter(payload);
  const metrics = payload.metrics || [];
  const decisions = payload.decisions || [];

  els.resultsLoading.hidden = true;
  els.resultsError.hidden = true;
  els.clearResultsBtn.hidden = payload.writable === false;
  els.exportCsvLink.href = `/api/export?dataset=${encodeURIComponent(state.dataset)}`;
  els.exportCsvLink.setAttribute("download", `ai-fog-${state.dataset}-metrics.csv`);

  if (metrics.length === 0) {
    els.resultsEmpty.hidden = false;
    els.resultsContent.hidden = true;
    els.resultsTakeaway.textContent = "Qualité de placement simulée, coût réel d'appel API et comparaison directe face à la recherche locale.";
    return;
  }

  els.resultsEmpty.hidden = true;
  els.resultsContent.hidden = false;

  const records = buildRunRecords(metrics, decisions);
  const groups = new Map();
  records.forEach((rec) => {
    if (!groups.has(rec._groupKey)) groups.set(rec._groupKey, []);
    groups.get(rec._groupKey).push(rec);
  });

  const localByGroup = new Map();
  const bestByGroup = new Map();

  groups.forEach((rows, key) => {
    const local = rows.find((r) => r.strategy === "local-search") || rows.find((r) => r.strategy === "oracle");
    if (local) localByGroup.set(key, local);
    bestByGroup.set(key, Math.min(...rows.map((r) => r._simMs)));
  });

  els.resultsTakeaway.textContent =
    `Source : ${payload.dataset_label || state.dataset} · ${records.length} exécution(s).`;

  const strategiesPresent = Array.from(new Set(records.map((r) => r.strategy)));
  let unbalanced = false;
  if (!state.filterScenario && groups.size > 1 && strategiesPresent.length > 1) {
    const cov = strategiesPresent.map((st) => new Set(records.filter((r) => r.strategy === st).map((r) => r._groupKey)));
    const first = cov[0];
    unbalanced = cov.some((s) => s.size !== first.size || [...s].some((k) => !first.has(k)));
  }
  els.resultsNotice.hidden = !unbalanced;
  if (unbalanced) {
    els.resultsNotice.textContent =
      "Attention : dans « Tous », les stratégies ne couvrent pas les mêmes scénarios. Choisissez un scénario précis pour comparer à conditions égales.";
  }

  renderBarChart(els.chartCompletion, records, (r) => r._simMs, "ms", false);
  renderBarChart(els.chartE2E, records, (r) => r._e2eMs, "ms", false);
  renderBarChart(els.chartDeadline, records, (r) => Number(r.deadline_satisfaction_pct ?? 0), "%", true);
  renderBarChart(els.chartNetwork, records, (r) => Number(r.network_monitor_units_per_s ?? 0), "u/s", false);

  const sorted = [...records].sort((a, b) => {
    if (a.scenario !== b.scenario) return String(a.scenario).localeCompare(String(b.scenario));
    if (Number(a.seed) !== Number(b.seed)) return Number(a.seed) - Number(b.seed);
    return strategyOrder(a.strategy) - strategyOrder(b.strategy);
  });

  els.metricsTbody.replaceChildren();
  let prevGroup = null;
  let altGroup = false;
  sorted.forEach((rec) => {
    const isNewGroup = prevGroup !== null && prevGroup !== rec._groupKey;
    if (isNewGroup) altGroup = !altGroup;
    const tr = document.createElement("tr");
    const rowClasses = [];
    if (isNewGroup) rowClasses.push("group-sep");
    if (altGroup) rowClasses.push("is-alt-group");
    if (rowClasses.length) tr.className = rowClasses.join(" ");
    prevGroup = rec._groupKey;

    const localRef = localByGroup.get(rec._groupKey);
    const bestSim = bestByGroup.get(rec._groupKey);
    const isBest = Math.abs(rec._simMs - bestSim) < 0.05;

    const scenTd = document.createElement("td");
    scenTd.textContent = rec.scenario;

    const stratTd = document.createElement("td");
    const sp = document.createElement("span");
    sp.className = `strat-pill ${toneForStrategy(rec.strategy)}`.trim();
    sp.textContent = strategyLabel(rec.strategy);
    stratTd.appendChild(sp);

    const simTd = document.createElement("td");
    simTd.className = `num-col${isBest ? " is-best" : ""}`;
    simTd.textContent = `${rec._simMs.toFixed(1)} ms`;

    const e2eTd = document.createElement("td");
    e2eTd.className = "num-col";
    e2eTd.textContent = `${rec._e2eMs.toFixed(1)} ms`;

    const dlTd = document.createElement("td");
    dlTd.className = "num-col";
    dlTd.textContent = `${Number(rec.deadline_satisfaction_pct ?? 0).toFixed(1)} %`;

    const netTd = document.createElement("td");
    netTd.className = "num-col";
    netTd.textContent = `${Number(rec.network_monitor_units_per_s ?? 0).toFixed(1)} u/s`;

    const placeTd = document.createElement("td");
    const plist = document.createElement("div");
    plist.className = "place-list";
    const hasTasks = TASK_ORDER.some((t) => rec._assignment[t]);
    if (hasTasks) {
      TASK_ORDER.forEach((task) => {
        const node = rec._assignment[task];
        if (!node) return;
        const item = document.createElement("span");
        const differs = localRef && localRef !== rec && localRef._assignment[task] && localRef._assignment[task] !== node;
        item.className = `place-item${differs ? " is-diff" : ""}`;
        item.textContent = `${task}→${node}`;
        plist.appendChild(item);
      });
    } else {
      plist.textContent = rec.placed_modules || "—";
    }
    placeTd.appendChild(plist);

    tr.append(scenTd, stratTd, simTd, e2eTd, dlTd, netTd, placeTd);
    els.metricsTbody.appendChild(tr);
  });
}

async function fetchStatus(scenario = state.archScenario) {
  const res = await fetch(`/api/status?scenario=${encodeURIComponent(scenario)}`);
  if (!res.ok) throw new Error(`HTTP ${res.status}`);
  const data = await res.json();
  state.status = data;
  renderStatusChips(data);
  if (els.archScenarioSelect.options.length === 0) {
    renderSelects(data);
    renderStrategies(data.strategies, data.gemini_configured);
    renderPromptPresets(data.prompt_presets);
  }
  renderTopology(data);
}

async function fetchResults() {
  els.resultsError.hidden = true;
  try {
    const params = new URLSearchParams({ dataset: state.dataset });
    if (state.filterScenario) params.set("scenario", state.filterScenario);
    const res = await fetch(`/api/results?${params.toString()}`);
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    renderResults(await res.json());
  } catch (err) {
    els.resultsLoading.hidden = true;
    els.resultsContent.hidden = true;
    els.resultsEmpty.hidden = true;
    els.resultsError.hidden = false;
    els.resultsErrorDetail.textContent = `Erreur : ${err.message}`;
  }
}

function showLogs(text) {
  if (!text) return;
  els.logsDisclosure.hidden = false;
  els.runLogsPre.textContent = text;
}

function startLiveFeedback(strategies, scenario) {
  if (state.timerHandle) clearInterval(state.timerHandle);
  const start = performance.now();
  els.liveFeedbackPanel.hidden = false;
  els.liveStatusTitle.textContent = `Exécution sur ${scenario}`;
  els.liveMeta.textContent = `0 / ${strategies.length} · 0.0 s`;
  els.liveProgressBar.style.width = "0%";
  els.liveStrategySteps.replaceChildren();

  strategies.forEach((st) => {
    const li = document.createElement("li");
    li.className = "step-pill";
    li.dataset.strategy = st;
    li.textContent = `${strategyLabel(st)} : en attente`;
    els.liveStrategySteps.appendChild(li);
  });

  state.timerHandle = setInterval(() => {
    const sec = ((performance.now() - start) / 1000).toFixed(1);
    const count = els.liveMeta.textContent.split("·")[0].trim();
    els.liveMeta.textContent = `${count} · ${sec} s`;
  }, 100);
}

function updateStep(strategy, cls, msg) {
  const el = els.liveStrategySteps.querySelector(`[data-strategy='${strategy}']`);
  if (!el) return;
  el.className = `step-pill ${cls}`.trim();
  el.textContent = `${strategyLabel(strategy)} : ${msg}`;
}

function setCheckedStrategies(ids) {
  const set = new Set(ids);
  els.strategyList.querySelectorAll("input[type='checkbox']").forEach((cb) => {
    cb.checked = set.has(cb.value);
  });
  showFormError("");
}

els.themeToggle.addEventListener("click", () => {
  const cur = document.documentElement.getAttribute("data-theme") || "light";
  applyTheme(cur === "dark" ? "light" : "dark");
});

els.archScenarioSelect.addEventListener("change", () => {
  state.archScenario = els.archScenarioSelect.value;
  fetchStatus(state.archScenario);
});

els.scenarioSelect.addEventListener("change", () => {
  state.runScenario = els.scenarioSelect.value;
  updateScenarioHelp();
  fetchPromptPreview(state.runScenario);
});

els.datasetSelect.addEventListener("change", () => {
  state.dataset = els.datasetSelect.value;
  state.filterScenario = "";
  fetchResults();
});

els.filterScenarioSelect.addEventListener("change", () => {
  state.filterScenario = els.filterScenarioSelect.value;
  fetchResults();
});

els.selectPerTaskBtn.addEventListener("click", () => {
  setCheckedStrategies((state.status?.strategies || []).filter((s) => s.scope === "Par module").map((s) => s.id));
});

els.selectGlobalBtn.addEventListener("click", () => {
  setCheckedStrategies((state.status?.strategies || []).filter((s) => s.scope === "Globale").map((s) => s.id));
});

els.selectAllBtn.addEventListener("click", () => {
  setCheckedStrategies((state.status?.strategies || []).map((s) => s.id));
});

els.presetSelect.addEventListener("change", () => {
  const p = state.presets.find((item) => item.id === els.presetSelect.value);
  if (p) {
    els.promptInput.value = state.previewMode === "per_task" ? p.per_task_prompt : p.global_prompt;
    renderPromptPreview();
  }
});

els.resetPromptBtn.addEventListener("click", () => {
  if (state.presets[0]) {
    els.presetSelect.value = state.presets[0].id;
    els.promptInput.value = state.previewMode === "per_task"
      ? state.presets[0].per_task_prompt
      : state.presets[0].global_prompt;
    renderPromptPreview();
  }
});

els.promptInput.addEventListener("input", renderPromptPreview);

els.previewModeSelect.addEventListener("change", () => {
  state.previewMode = els.previewModeSelect.value;
  renderPromptPreview();
});

els.previewTaskSelect.addEventListener("change", () => {
  state.previewTask = els.previewTaskSelect.value;
  renderPromptPreview();
});

els.buildBtn.addEventListener("click", async () => {
  els.buildBtn.disabled = true;
  els.runProgressText.textContent = "Compilation...";
  showFormError("");
  try {
    const res = await fetch("/api/build", { method: "POST" });
    const data = await res.json();
    showLogs(data.output || "");
    if (!res.ok || !data.ok) {
      showFormError("Échec de compilation Java.");
    } else {
      els.runProgressText.textContent = "Compilation terminée.";
      await fetchStatus(state.archScenario);
    }
  } catch (err) {
    showFormError(`Erreur : ${err.message}`);
  } finally {
    els.buildBtn.disabled = false;
  }
});

els.clearResultsBtn.addEventListener("click", async () => {
  try {
    const res = await fetch("/api/results/clear", { method: "POST" });
    if (res.ok) await fetchResults();
  } catch (err) {
    els.resultsError.hidden = false;
    els.resultsErrorDetail.textContent = `Erreur : ${err.message}`;
  }
});

els.runForm.addEventListener("submit", async (event) => {
  event.preventDefault();
  showFormError("");
  const strategies = Array.from(els.strategyList.querySelectorAll("input:checked")).map((c) => c.value);
  if (strategies.length === 0) {
    showFormError("Sélectionnez au moins une stratégie.");
    return;
  }
  const runId = Number(els.runInput.value);
  if (!Number.isInteger(runId) || runId < 1) {
    showFormError("Numéro de run invalide (>= 1).");
    return;
  }

  const scenario = els.scenarioSelect.value;
  const systemPrompt = els.promptInput.value.trim();

  els.runBtn.disabled = true;
  els.buildBtn.disabled = true;
  els.resultsEmpty.hidden = true;
  els.resultsError.hidden = true;
  els.resultsLoading.hidden = false;
  els.resultsLoadingDetail.textContent = `Exécution sur ${scenario}...`;
  els.runProgressText.textContent = "En cours...";
  startLiveFeedback(strategies, scenario);

  let completedOk = false;
  try {
    const res = await fetch("/api/run/stream", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        scenario,
        strategies,
        run_id: runId,
        seed: DEFAULT_SEED,
        system_prompt: systemPrompt,
      }),
    });
    if (!res.ok) {
      const err = await res.json();
      throw new Error(err.error || `HTTP ${res.status}`);
    }

    const reader = res.body.getReader();
    const decoder = new TextDecoder("utf-8");
    let buffer = "";

    const handleEvent = (ev) => {
      if (ev.type === "build_start") {
        els.liveStatusTitle.textContent = "Compilation Java...";
      } else if (ev.type === "strategy_start") {
        els.liveStatusTitle.textContent = `${strategyLabel(ev.strategy)} (${ev.index + 1}/${ev.total})`;
        updateStep(ev.strategy, "is-running", "en cours");
      } else if (ev.type === "strategy_done") {
        const done = ev.index + (ev.ok ? 1 : 0);
        els.liveProgressBar.style.width = `${Math.round((done / ev.total) * 100)}%`;
        const elapsed = els.liveMeta.textContent.split("·")[1]?.trim() || "0.0 s";
        els.liveMeta.textContent = `${done} / ${ev.total} · ${elapsed}`;
        const sec = (Number(ev.elapsed_ms || 0) / 1000).toFixed(1);
        updateStep(ev.strategy, ev.ok ? "is-done" : "is-failed", ev.ok ? `${sec} s` : "échec");
        if (ev.results) {
          state.dataset = "ui-web";
          els.datasetSelect.value = "ui-web";
          state.filterScenario = scenario;
          els.filterScenarioSelect.value = scenario;
          renderResults(ev.results);
          if (ev.ok) els.resultsLoading.hidden = false;
        }
      } else if (ev.type === "error") {
        els.resultsLoading.hidden = true;
        els.resultsError.hidden = false;
        els.resultsErrorDetail.textContent = ev.error || "Erreur pendant la simulation.";
        showFormError(ev.error || "La simulation a échoué.");
        showLogs(ev.logs || "");
        if (ev.results) renderResults(ev.results);
        els.liveStatusTitle.textContent = "Interrompu";
        els.runProgressText.textContent = "Échec.";
      } else if (ev.type === "complete") {
        completedOk = true;
        els.liveProgressBar.style.width = "100%";
        showLogs(ev.logs || "");
        state.dataset = "ui-web";
        els.datasetSelect.value = "ui-web";
        state.filterScenario = scenario;
        els.filterScenarioSelect.value = scenario;
        renderResults(ev.results);
        els.liveStatusTitle.textContent = "Terminé";
        els.runProgressText.textContent = "Simulation terminée.";
      }
    };

    while (true) {
      const { value, done } = await reader.read();
      if (done) break;
      buffer += decoder.decode(value, { stream: true });
      let nl = buffer.indexOf("\n");
      while (nl >= 0) {
        const line = buffer.slice(0, nl).trim();
        buffer = buffer.slice(nl + 1);
        if (line) handleEvent(JSON.parse(line));
        nl = buffer.indexOf("\n");
      }
    }
    if (buffer.trim()) handleEvent(JSON.parse(buffer.trim()));
    if (completedOk) await fetchStatus(state.archScenario);
  } catch (err) {
    els.resultsLoading.hidden = true;
    els.resultsError.hidden = false;
    els.resultsErrorDetail.textContent = `Erreur : ${err.message}`;
    showFormError(`Erreur : ${err.message}`);
  } finally {
    if (state.timerHandle) {
      clearInterval(state.timerHandle);
      state.timerHandle = null;
    }
    els.runBtn.disabled = false;
    els.buildBtn.disabled = false;
  }
});

(async function init() {
  initTheme();
  if (typeof ResizeObserver !== "undefined" && els.topologyCanvas) {
    new ResizeObserver(() => requestAnimationFrame(drawTopologyLinks)).observe(els.topologyCanvas);
  }
  window.addEventListener("resize", () => requestAnimationFrame(drawTopologyLinks));
  try {
    await fetchStatus(state.archScenario);
    await Promise.all([fetchPromptPreview(state.runScenario), fetchResults()]);
  } catch (err) {
    els.resultsError.hidden = false;
    els.resultsErrorDetail.textContent = `Initialisation impossible : ${err.message}`;
  }
})();
