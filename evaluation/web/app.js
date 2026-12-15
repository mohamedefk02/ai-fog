"use strict";

const state = {
  status: null,
  selectedKind: "node",
  selectedId: "fog-b",
  archScenario: "high-risk-b",
  runScenario: "baseline",
  filterScenario: "",
  presets: [],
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
  tasksTbody: document.getElementById("tasks-tbody"),
  scenarioSelect: document.getElementById("scenario-select"),
  scenarioHelp: document.getElementById("scenario-help"),
  seedInput: document.getElementById("seed-input"),
  runInput: document.getElementById("run-input"),
  strategyList: document.getElementById("strategy-list"),
  selectDetBtn: document.getElementById("select-deterministic-btn"),
  selectAllBtn: document.getElementById("select-all-btn"),
  presetSelect: document.getElementById("preset-select"),
  resetPromptBtn: document.getElementById("reset-prompt-btn"),
  promptInput: document.getElementById("system-prompt-input"),
  promptCharCount: document.getElementById("prompt-char-count"),
  runForm: document.getElementById("run-form"),
  runBtn: document.getElementById("run-btn"),
  buildBtn: document.getElementById("build-btn"),
  formFeedback: document.getElementById("form-feedback"),
  runProgressText: document.getElementById("run-progress-text"),
  liveFeedbackPanel: document.getElementById("live-feedback-panel"),
  liveStatusTitle: document.getElementById("live-status-title"),
  liveStepCounter: document.getElementById("live-step-counter"),
  liveElapsedTimer: document.getElementById("live-elapsed-timer"),
  liveProgressTrack: document.getElementById("live-progress-track"),
  liveProgressBar: document.getElementById("live-progress-bar"),
  liveStrategySteps: document.getElementById("live-strategy-steps"),
  liveEventsList: document.getElementById("live-events-list"),
  filterScenarioSelect: document.getElementById("filter-scenario-select"),
  clearResultsBtn: document.getElementById("clear-results-btn"),
  resultsLoading: document.getElementById("results-loading"),
  resultsLoadingDetail: document.getElementById("results-loading-detail"),
  resultsError: document.getElementById("results-error"),
  resultsErrorDetail: document.getElementById("results-error-detail"),
  resultsEmpty: document.getElementById("results-empty"),
  resultsContent: document.getElementById("results-content"),
  chartCompletion: document.getElementById("chart-completion"),
  chartDeadline: document.getElementById("chart-deadline"),
  chartNetwork: document.getElementById("chart-network"),
  chartOverhead: document.getElementById("chart-overhead"),
  metricsTbody: document.getElementById("metrics-tbody"),
  decisionsTbody: document.getElementById("decisions-tbody"),
  decisionsCount: document.getElementById("decisions-count"),
  logsDisclosure: document.getElementById("logs-disclosure"),
  runLogsPre: document.getElementById("run-logs-pre"),
};

function applyTheme(theme) {
  document.documentElement.setAttribute("data-theme", theme);
  const dark = theme === "dark";
  els.themeToggle.setAttribute("aria-pressed", String(dark));
  els.themeToggle.textContent = dark ? "Mode clair" : "Mode sombre";
  try {
    localStorage.setItem("ai-fog-theme", theme);
  } catch (_) {
    /* ignore storage error */
  }
}

function initTheme() {
  let saved = "light";
  try {
    const stored = localStorage.getItem("ai-fog-theme");
    if (stored === "dark" || stored === "light") saved = stored;
  } catch (_) {
    /* default light */
  }
  applyTheme(saved);
}

function riskClass(risk) {
  if (risk >= 0.5) return "risk-high";
  if (risk >= 0.15) return "risk-mid";
  return "risk-low";
}

function riskLabel(risk) {
  return `${Math.round(risk * 100)} %`;
}

function showFormError(message) {
  if (!message) {
    els.formFeedback.hidden = true;
    els.formFeedback.textContent = "";
    return;
  }
  els.formFeedback.textContent = message;
  els.formFeedback.hidden = false;
}

function renderStatusChips(data) {
  els.buildStatus.textContent = data.build_current ? "Java compilé" : "Compilation requise";
  els.buildStatus.className = `status-chip ${data.build_current ? "is-ok" : "is-warn"}`;

  els.geminiStatus.textContent = data.gemini_configured
    ? "Clé Gemini détectée"
    : "Sans clé Gemini (IA désactivée)";
  els.geminiStatus.className = `status-chip ${data.gemini_configured ? "is-ok" : "is-warn"}`;
}

function renderScenarioSelects(scenarios) {
  const buildOptions = (select, selectedId, includeAll = false) => {
    select.replaceChildren();
    if (includeAll) {
      const opt = document.createElement("option");
      opt.value = "";
      opt.textContent = "Tous les scénarios";
      select.appendChild(opt);
    }
    scenarios.forEach((sc) => {
      const opt = document.createElement("option");
      opt.value = sc.id;
      opt.textContent = sc.label;
      if (sc.id === selectedId) opt.selected = true;
      select.appendChild(opt);
    });
  };

  buildOptions(els.archScenarioSelect, state.archScenario);
  buildOptions(els.scenarioSelect, state.runScenario);
  buildOptions(els.filterScenarioSelect, state.filterScenario, true);
  updateScenarioHelp();
}

function updateScenarioHelp() {
  const sc = state.status?.scenarios?.find((item) => item.id === els.scenarioSelect.value);
  els.scenarioHelp.textContent = sc ? sc.description : "";
}

function createNodeButton(node) {
  const btn = document.createElement("button");
  btn.type = "button";
  btn.dataset.nodeId = node.id;
  btn.className = `node-btn${node.available ? "" : " is-offline"}`;
  btn.setAttribute("aria-pressed", String(state.selectedKind === "node" && state.selectedId === node.id));

  const head = document.createElement("div");
  head.className = "node-btn-head";
  const title = document.createElement("span");
  title.textContent = node.id === "cloud" ? "Cloud Datacenter" : node.id;
  const badge = document.createElement("span");
  badge.className = `risk-pill ${riskClass(node.failure_risk)}`;
  badge.textContent = `Risque ${riskLabel(node.failure_risk)}`;
  head.append(title, badge);

  const meta = document.createElement("span");
  meta.className = "node-btn-meta";
  meta.textContent = `${node.mips} MIPS · ${node.ram_mb} Mo`;

  const net = document.createElement("span");
  net.className = "node-btn-meta";
  const statusText = node.available ? (node.trusted ? "Disponible" : "Non fiable") : "Hors ligne";
  const linkInfo = node.id === "cloud"
    ? `${Math.round(node.uplink_bps / 1000)} ko/s`
    : `${node.latency_ms} ms · ${Math.round(node.uplink_bps / 1000)} ko/s`;
  net.textContent = `${linkInfo} · ${statusText}`;

  btn.append(head, meta, net);
  btn.addEventListener("click", () => {
    state.selectedKind = "node";
    state.selectedId = node.id;
    renderNodesAndTasks(state.status);
  });
  return btn;
}

function createClientButton(task) {
  const btn = document.createElement("button");
  btn.type = "button";
  btn.dataset.clientId = task.id;
  btn.className = "client-btn";
  btn.setAttribute("aria-pressed", String(state.selectedKind === "client" && state.selectedId === task.id));

  const head = document.createElement("div");
  head.className = "node-btn-head";
  const title = document.createElement("span");
  title.textContent = `Client ${task.id}`;
  head.appendChild(title);
  if (task.sensitive) {
    const badge = document.createElement("span");
    badge.className = "risk-pill risk-mid";
    badge.textContent = "Sensible";
    head.appendChild(badge);
  }

  const meta = document.createElement("span");
  meta.className = "node-btn-meta";
  const kb = (task.bytes / 1024).toFixed(task.bytes >= 10240 ? 0 : 1);
  meta.textContent = `${task.mips} MIPS · ${kb} ko`;

  const deadline = document.createElement("span");
  deadline.className = "node-btn-meta";
  deadline.textContent = `Délai max : ${task.deadline_ms} ms`;

  btn.append(head, meta, deadline);
  btn.addEventListener("click", () => {
    state.selectedKind = "client";
    state.selectedId = task.id;
    renderNodesAndTasks(state.status);
  });
  return btn;
}

function drawTopologyLinks() {
  const svg = els.topologySvg;
  const canvas = els.topologyCanvas;
  if (!svg || !canvas || !state.status) return;
  svg.replaceChildren();

  const rect = canvas.getBoundingClientRect();
  if (rect.width === 0 || rect.height === 0 || window.innerWidth <= 880) return;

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
    const path = document.createElementNS(ns, "path");
    path.setAttribute("d", d);
    path.setAttribute("class", cls);
    svg.appendChild(path);
  };

  const orchEl = els.orchestratorBox;
  const gwEl = els.gatewayBox;
  if (!orchEl) return;
  const orch = boxOf(orchEl);

  if (gwEl) {
    const gw = boxOf(gwEl);
    addPath(`M ${orch.right} ${orch.cy} L ${gw.left} ${gw.cy}`, "topo-link-control");
  }

  // 1. Clients IoT -> Orchestrateur AI-Fog (non-crossing converging curves in Lane 1)
  els.clientsRow.querySelectorAll("[data-client-id]").forEach((clientEl) => {
    const cl = boxOf(clientEl);
    const midY = (cl.bottom + orch.top) / 2;
    addPath(`M ${cl.x} ${cl.bottom} C ${cl.x} ${midY}, ${orch.x} ${midY}, ${orch.x} ${orch.top}`, "topo-link");
  });

  // 2. Orchestrateur AI-Fog -> Nœuds Fog et Cloud (non-crossing fan-out in Lane 2)
  const nodesById = new Map(state.status.nodes.map((n) => [n.id, n]));
  els.targetsRow.querySelectorAll("[data-node-id]").forEach((targetEl) => {
    const node = nodesById.get(targetEl.dataset.nodeId);
    const tg = boxOf(targetEl);
    const midY = (orch.bottom + tg.top) / 2;
    const isDegraded = (state.archScenario === "congested" || state.archScenario === "high-latency")
      && node && node.id === "fog-b";
    const cls = node && !node.available
      ? "topo-link-offline"
      : isDegraded
        ? "topo-link-degraded"
        : "topo-link";
    addPath(`M ${orch.x} ${orch.bottom} C ${orch.x} ${midY}, ${tg.x} ${midY}, ${tg.x} ${tg.top}`, cls);
  });
}

function renderInspector(data) {
  els.nodeInspector.replaceChildren();
  const h3 = document.createElement("h3");
  const dl = document.createElement("dl");
  dl.className = "inspector-list";

  let rows = [];
  if (state.selectedKind === "client") {
    const task = data.tasks.find((t) => t.id === state.selectedId);
    if (task) {
      h3.textContent = `Client IoT : ${task.id}`;
      rows = [
        ["Nœud passerelle", task.source],
        ["CPU module requis", `${task.mips} MIPS`],
        ["RAM module requise", `${task.ram_mb} Mo`],
        ["Taille des données", `${task.bytes.toLocaleString("fr-FR")} octets`],
        ["Délai maximal", `${task.deadline_ms} ms`],
        ["Données sensibles", task.sensitive ? "Oui (nœud fiable requis)" : "Non"],
        ["Période d'émission", `${task.period_s} s`],
      ];
    }
  }

  if (rows.length === 0) {
    const selected = data.nodes.find((n) => n.id === state.selectedId) || data.nodes[0];
    if (selected) {
      state.selectedKind = "node";
      state.selectedId = selected.id;
      h3.textContent = `${selected.label} (${selected.id})`;
      rows = [
        ["CPU total", `${selected.mips} MIPS`],
        ["RAM totale", `${selected.ram_mb} Mo`],
        ["Bande passante", `${selected.uplink_bps.toLocaleString("fr-FR")} o/s`],
        ["Latence montante", `${selected.latency_ms} ms`],
        ["Disponible", selected.available ? "Oui" : "Non"],
        ["Confiance (données sensibles)", selected.trusted ? "Fiable" : "Non fiable"],
        ["Risque de panne prédit", riskLabel(selected.failure_risk)],
      ];
    }
  }

  rows.forEach(([label, value]) => {
    const wrap = document.createElement("div");
    wrap.className = "inspector-row";
    const dt = document.createElement("dt");
    dt.textContent = label;
    const dd = document.createElement("dd");
    dd.textContent = value;
    wrap.append(dt, dd);
    dl.appendChild(wrap);
  });
  els.nodeInspector.append(h3, dl);
}

function renderNodesAndTasks(data) {
  els.clientsRow.replaceChildren();
  els.targetsRow.replaceChildren();

  data.tasks.forEach((task) => {
    els.clientsRow.appendChild(createClientButton(task));
  });

  const order = ["fog-a", "fog-b", "fog-c", "cloud"];
  const sortedNodes = [...data.nodes].sort((a, b) => order.indexOf(a.id) - order.indexOf(b.id));
  sortedNodes.forEach((node) => {
    els.targetsRow.appendChild(createNodeButton(node));
  });

  renderInspector(data);
  requestAnimationFrame(drawTopologyLinks);

  els.tasksTbody.replaceChildren();
  data.tasks.forEach((task) => {
    const tr = document.createElement("tr");
    const cells = [
      task.id,
      task.source,
      String(task.mips),
      String(task.ram_mb),
      task.bytes.toLocaleString("fr-FR"),
      String(task.deadline_ms),
      task.sensitive ? "Oui (nœud fiable requis)" : "Non",
      String(task.period_s),
    ];
    cells.forEach((text) => {
      const td = document.createElement("td");
      td.textContent = text;
      tr.appendChild(td);
    });
    els.tasksTbody.appendChild(tr);
  });
}

function renderStrategies(strategies, geminiConfigured) {
  const previousChecked = new Set(
    Array.from(els.strategyList.querySelectorAll("input:checked")).map((input) => input.value)
  );
  const initialDefault = previousChecked.size === 0;
  els.strategyList.replaceChildren();

  strategies.forEach((st) => {
    const label = document.createElement("label");
    label.className = "strategy-option";
    label.setAttribute("for", `strat-${st.id}`);

    const checkbox = document.createElement("input");
    checkbox.type = "checkbox";
    checkbox.id = `strat-${st.id}`;
    checkbox.name = "strategies";
    checkbox.value = st.id;
    const isDeterministic = !st.requires_key;
    checkbox.checked = initialDefault
      ? isDeterministic || (geminiConfigured && st.id === "ai-global")
      : previousChecked.has(st.id);

    const textWrap = document.createElement("div");
    const title = document.createElement("div");
    title.className = "strategy-title";
    const nameSpan = document.createElement("span");
    nameSpan.textContent = st.label;
    const scope = document.createElement("span");
    scope.className = "scope-tag";
    scope.textContent = st.scope;
    title.append(nameSpan, scope);

    if (st.requires_key) {
      const keyTag = document.createElement("span");
      keyTag.className = `risk-pill ${geminiConfigured ? "risk-low" : "risk-mid"}`;
      keyTag.textContent = geminiConfigured ? "Gemini prêt" : "Clé requise";
      title.appendChild(keyTag);
    }

    const desc = document.createElement("p");
    desc.className = "strategy-desc";
    desc.textContent = st.summary;
    textWrap.append(title, desc);
    label.append(checkbox, textWrap);
    els.strategyList.appendChild(label);
  });
}

function renderPromptPresets(presets) {
  state.presets = presets;
  els.presetSelect.replaceChildren();
  presets.forEach((preset) => {
    const opt = document.createElement("option");
    opt.value = preset.id;
    opt.textContent = preset.label;
    els.presetSelect.appendChild(opt);
  });
  if (!els.promptInput.value && presets.length > 0) {
    els.promptInput.value = presets[0].global_prompt;
    updatePromptCount();
  }
}

function updatePromptCount() {
  els.promptCharCount.textContent = `${els.promptInput.value.length} / 2000 caractères`;
}

function renderBarChart(container, rows, field, unit, toneResolver) {
  container.replaceChildren();
  const grouped = new Map();
  rows.forEach((row) => {
    const val = Number(row[field]);
    if (!Number.isFinite(val)) return;
    if (!grouped.has(row.strategy)) grouped.set(row.strategy, []);
    grouped.get(row.strategy).push(val);
  });

  if (grouped.size === 0) {
    const p = document.createElement("p");
    p.className = "muted";
    p.textContent = "Aucune donnée numérique pour ce graphique.";
    container.appendChild(p);
    return;
  }

  const averages = Array.from(grouped.entries()).map(([strategy, vals]) => ({
    strategy,
    value: vals.reduce((a, b) => a + b, 0) / vals.length,
  }));
  const maxVal = Math.max(...averages.map((item) => item.value), 1);

  averages.forEach((item) => {
    const row = document.createElement("div");
    row.className = "bar-row";

    const line = document.createElement("div");
    line.className = "bar-label-line";
    const name = document.createElement("span");
    name.textContent = item.strategy;
    const num = document.createElement("span");
    num.textContent = `${item.value.toFixed(1)} ${unit}`;
    line.append(name, num);

    const track = document.createElement("div");
    track.className = "bar-track";
    const fill = document.createElement("div");
    const tone = toneResolver(item.strategy);
    fill.className = `bar-fill ${tone}`.trim();
    const widthPct = Math.max(2, Math.min(100, (item.value / maxVal) * 100));
    fill.style.width = `${widthPct.toFixed(1)}%`;
    track.appendChild(fill);

    row.append(line, track);
    container.appendChild(row);
  });
}

function renderResults(payload) {
  const metrics = payload.metrics || [];
  const decisions = payload.decisions || [];

  els.resultsLoading.hidden = true;
  els.resultsError.hidden = true;

  if (metrics.length === 0) {
    els.resultsEmpty.hidden = false;
    els.resultsContent.hidden = true;
    return;
  }

  els.resultsEmpty.hidden = true;
  els.resultsContent.hidden = false;

  const toneFor = (strategy) => {
    if (strategy === "ai-global" || strategy === "ai") return "is-accent";
    if (strategy === "oracle" || strategy === "local-search") return "is-ok";
    return "";
  };

  renderBarChart(els.chartCompletion, metrics, "avg_completion_ms", "ms", toneFor);
  renderBarChart(els.chartDeadline, metrics, "deadline_satisfaction_pct", "%", toneFor);
  renderBarChart(els.chartNetwork, metrics, "network_monitor_units_per_s", "u/s", toneFor);
  renderBarChart(els.chartOverhead, metrics, "decision_overhead_ms", "ms", toneFor);

  els.metricsTbody.replaceChildren();
  [...metrics].reverse().forEach((m) => {
    const tr = document.createElement("tr");
    const cells = [
      m.strategy,
      m.scenario,
      `${m.run} / ${m.seed}`,
      String(m.completed_tasks ?? 0),
      Number(m.avg_completion_ms ?? 0).toFixed(1),
      Number(m.deadline_satisfaction_pct ?? 0).toFixed(1),
      Number(m.network_monitor_units_per_s ?? 0).toFixed(1),
      Number(m.decision_overhead_ms ?? 0).toFixed(1),
      m.placed_modules || "",
    ];
    cells.forEach((text) => {
      const td = document.createElement("td");
      td.textContent = text;
      tr.appendChild(td);
    });
    els.metricsTbody.appendChild(tr);
  });

  els.decisionsCount.textContent = String(decisions.length);
  els.decisionsTbody.replaceChildren();
  [...decisions].reverse().forEach((d) => {
    const tr = document.createElement("tr");
    const cells = [
      d.strategy,
      d.scenario,
      String(d.run ?? ""),
      d.task,
      d.valid_actions || "",
      d.selected_node || "",
      d.model || "",
      Number(d.response_ms ?? 0).toFixed(1),
      d.response_valid ? "Oui" : "Non",
      d.reason || "",
    ];
    cells.forEach((text) => {
      const td = document.createElement("td");
      td.textContent = text;
      tr.appendChild(td);
    });
    els.decisionsTbody.appendChild(tr);
  });
}

async function fetchStatus(scenario = state.archScenario) {
  const res = await fetch(`/api/status?scenario=${encodeURIComponent(scenario)}`);
  if (!res.ok) throw new Error(`HTTP ${res.status}`);
  const data = await res.json();
  state.status = data;
  renderStatusChips(data);
  if (els.archScenarioSelect.options.length === 0) {
    renderScenarioSelects(data.scenarios);
    renderStrategies(data.strategies, data.gemini_configured);
    renderPromptPresets(data.prompt_presets);
  }
  renderNodesAndTasks(data);
}

async function fetchResults() {
  els.resultsError.hidden = true;
  try {
    const url = state.filterScenario
      ? `/api/results?scenario=${encodeURIComponent(state.filterScenario)}`
      : "/api/results";
    const res = await fetch(url);
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    const data = await res.json();
    renderResults(data);
  } catch (err) {
    els.resultsLoading.hidden = true;
    els.resultsContent.hidden = true;
    els.resultsEmpty.hidden = true;
    els.resultsError.hidden = false;
    els.resultsErrorDetail.textContent = `Erreur réseau lors de la lecture des résultats : ${err.message}`;
  }
}

function showLogs(text) {
  if (!text) return;
  els.logsDisclosure.hidden = false;
  els.runLogsPre.textContent = text;
}

els.themeToggle.addEventListener("click", () => {
  const current = document.documentElement.getAttribute("data-theme") || "light";
  applyTheme(current === "dark" ? "light" : "dark");
});

els.archScenarioSelect.addEventListener("change", async () => {
  state.archScenario = els.archScenarioSelect.value;
  await fetchStatus(state.archScenario);
});

els.scenarioSelect.addEventListener("change", () => {
  state.runScenario = els.scenarioSelect.value;
  updateScenarioHelp();
});

els.filterScenarioSelect.addEventListener("change", () => {
  state.filterScenario = els.filterScenarioSelect.value;
  fetchResults();
});

els.selectDetBtn.addEventListener("click", () => {
  const det = new Set(
    (state.status?.strategies || []).filter((s) => !s.requires_key).map((s) => s.id)
  );
  els.strategyList.querySelectorAll("input[type='checkbox']").forEach((cb) => {
    cb.checked = det.has(cb.value);
  });
  showFormError("");
});

els.selectAllBtn.addEventListener("click", () => {
  els.strategyList.querySelectorAll("input[type='checkbox']").forEach((cb) => {
    cb.checked = true;
  });
  showFormError("");
});

els.presetSelect.addEventListener("change", () => {
  const preset = state.presets.find((p) => p.id === els.presetSelect.value);
  if (preset) {
    els.promptInput.value = preset.global_prompt;
    updatePromptCount();
  }
});

els.resetPromptBtn.addEventListener("click", () => {
  const aligned = state.presets[0];
  if (aligned) {
    els.presetSelect.value = aligned.id;
    els.promptInput.value = aligned.global_prompt;
    updatePromptCount();
  }
});

els.promptInput.addEventListener("input", updatePromptCount);

els.buildBtn.addEventListener("click", async () => {
  els.buildBtn.disabled = true;
  els.runProgressText.textContent = "Compilation Java en cours...";
  showFormError("");
  try {
    const res = await fetch("/api/build", { method: "POST" });
    const data = await res.json();
    showLogs(data.output || "");
    if (!res.ok || !data.ok) {
      showFormError("La compilation Java a échoué. Ouvrez le journal de sortie ci-dessous.");
    } else {
      els.runProgressText.textContent = "Compilation Java terminée.";
      await fetchStatus(state.archScenario);
    }
  } catch (err) {
    showFormError(`Impossible de joindre le serveur de compilation : ${err.message}`);
  } finally {
    els.buildBtn.disabled = false;
  }
});

els.clearResultsBtn.addEventListener("click", async () => {
  try {
    const res = await fetch("/api/results/clear", { method: "POST" });
    if (res.ok) {
      await fetchResults();
    }
  } catch (err) {
    els.resultsError.hidden = false;
    els.resultsErrorDetail.textContent = `Erreur lors de l'effacement : ${err.message}`;
  }
});

function startLiveFeedback(strategies, scenario) {
  if (state.timerHandle) clearInterval(state.timerHandle);
  const startTime = performance.now();

  els.liveFeedbackPanel.hidden = false;
  els.liveStatusTitle.textContent = `Exécution sur ${scenario}`;
  els.liveStepCounter.textContent = `0 / ${strategies.length}`;
  els.liveElapsedTimer.textContent = "0.0 s";
  setLiveProgress(0);

  els.liveStrategySteps.replaceChildren();
  strategies.forEach((strategy) => {
    const li = document.createElement("li");
    li.className = "strategy-step";
    li.dataset.strategy = strategy;
    li.textContent = `${strategy} : En attente`;
    els.liveStrategySteps.appendChild(li);
  });

  els.liveEventsList.replaceChildren();
  appendLiveEvent("Initialisation de la file d'exécution...");

  state.timerHandle = setInterval(() => {
    const sec = (performance.now() - startTime) / 1000;
    els.liveElapsedTimer.textContent = `${sec.toFixed(1)} s`;
  }, 100);
}

function stopLiveTimer() {
  if (state.timerHandle) {
    clearInterval(state.timerHandle);
    state.timerHandle = null;
  }
}

function setLiveProgress(percent) {
  const clamped = Math.max(0, Math.min(100, Math.round(percent)));
  els.liveProgressBar.style.width = `${clamped}%`;
  els.liveProgressTrack.setAttribute("aria-valuenow", String(clamped));
}

function updateStrategyStep(strategy, statusClass, text) {
  const item = els.liveStrategySteps.querySelector(`[data-strategy='${strategy}']`);
  if (!item) return;
  item.className = `strategy-step ${statusClass}`.trim();
  item.textContent = `${strategy} : ${text}`;
}

function appendLiveEvent(text) {
  const li = document.createElement("li");
  li.textContent = text;
  els.liveEventsList.appendChild(li);
  els.liveEventsList.scrollTop = els.liveEventsList.scrollHeight;
}

els.runForm.addEventListener("submit", async (event) => {
  event.preventDefault();
  showFormError("");

  const strategies = Array.from(els.strategyList.querySelectorAll("input:checked")).map(
    (cb) => cb.value
  );
  if (strategies.length === 0) {
    showFormError("Sélectionnez au moins une stratégie à exécuter.");
    return;
  }

  const runId = Number(els.runInput.value);
  const seed = Number(els.seedInput.value);
  if (!Number.isInteger(runId) || runId < 1 || !Number.isInteger(seed) || seed < 0) {
    showFormError("Le numéro de run (>= 1) et la graine (>= 0) doivent être des entiers valides.");
    return;
  }

  const scenario = els.scenarioSelect.value;
  const systemPrompt = els.promptInput.value.trim();

  els.runBtn.disabled = true;
  els.buildBtn.disabled = true;
  els.resultsEmpty.hidden = true;
  els.resultsError.hidden = true;
  els.resultsLoading.hidden = false;
  els.resultsLoadingDetail.textContent = `Exécution en direct de ${strategies.join(", ")} sur ${scenario}...`;
  els.runProgressText.textContent = "Simulation en cours...";
  startLiveFeedback(strategies, scenario);

  let finishedCleanly = false;
  try {
    const res = await fetch("/api/run/stream", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        scenario,
        strategies,
        run_id: runId,
        seed,
        system_prompt: systemPrompt,
      }),
    });

    if (!res.ok) {
      const errData = await res.json();
      throw new Error(errData.error || `HTTP ${res.status}`);
    }

    const reader = res.body.getReader();
    const decoder = new TextDecoder("utf-8");
    let buffer = "";

    const handleEvent = (ev) => {
      if (ev.type === "build_start") {
        els.liveStatusTitle.textContent = "Compilation Java en cours...";
        appendLiveEvent(ev.message || "Compilation Java...");
      } else if (ev.type === "build_done") {
        appendLiveEvent(ev.ok ? "Compilation Java terminée." : "Échec de la compilation Java.");
      } else if (ev.type === "strategy_start") {
        els.liveStatusTitle.textContent = `Stratégie active : ${ev.strategy} (${ev.index + 1}/${ev.total})`;
        els.liveStepCounter.textContent = `${ev.index} / ${ev.total}`;
        els.resultsLoadingDetail.textContent = `Exécution de ${ev.strategy} (${ev.index + 1}/${ev.total})...`;
        updateStrategyStep(ev.strategy, "is-running", "En cours...");
        appendLiveEvent(`[${ev.strategy}] Démarrage...`);
      } else if (ev.type === "log") {
        appendLiveEvent(`[${ev.strategy}] ${ev.summary}`);
      } else if (ev.type === "strategy_done") {
        const doneCount = ev.index + (ev.ok ? 1 : 0);
        setLiveProgress((doneCount / ev.total) * 100);
        els.liveStepCounter.textContent = `${doneCount} / ${ev.total}`;
        const sec = (Number(ev.elapsed_ms || 0) / 1000).toFixed(1);
        updateStrategyStep(ev.strategy, ev.ok ? "is-done" : "is-failed", ev.ok ? `Terminée (${sec} s)` : "Échec");
        if (ev.results) {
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
        els.liveStatusTitle.textContent = "Exécution interrompue";
        els.runProgressText.textContent = "Simulation interrompue sur erreur.";
      } else if (ev.type === "complete") {
        finishedCleanly = true;
        setLiveProgress(100);
        showLogs(ev.logs || "");
        state.filterScenario = scenario;
        els.filterScenarioSelect.value = scenario;
        renderResults(ev.results);
        els.liveStatusTitle.textContent = `Lot terminé (${ev.completed_strategies.length} stratégies)`;
        els.runProgressText.textContent = `Lot terminé (${ev.completed_strategies.join(", ")}).`;
        appendLiveEvent("Toutes les stratégies sélectionnées ont terminé.");
      }
    };

    while (true) {
      const { value, done } = await reader.read();
      if (done) break;
      buffer += decoder.decode(value, { stream: true });
      let newlineIndex = buffer.indexOf("\n");
      while (newlineIndex >= 0) {
        const line = buffer.slice(0, newlineIndex).trim();
        buffer = buffer.slice(newlineIndex + 1);
        if (line) handleEvent(JSON.parse(line));
        newlineIndex = buffer.indexOf("\n");
      }
    }
    if (buffer.trim()) handleEvent(JSON.parse(buffer.trim()));
    if (finishedCleanly) await fetchStatus(state.archScenario);
  } catch (err) {
    els.resultsLoading.hidden = true;
    els.resultsError.hidden = false;
    els.resultsErrorDetail.textContent = `Erreur réseau ou serveur : ${err.message}`;
    showFormError(`Erreur réseau ou serveur : ${err.message}`);
    els.liveStatusTitle.textContent = "Erreur de communication";
  } finally {
    stopLiveTimer();
    els.runBtn.disabled = false;
    els.buildBtn.disabled = false;
  }
});

(async function init() {
  initTheme();
  if (typeof ResizeObserver !== "undefined" && els.topologyCanvas) {
    const observer = new ResizeObserver(() => requestAnimationFrame(drawTopologyLinks));
    observer.observe(els.topologyCanvas);
  }
  window.addEventListener("resize", () => requestAnimationFrame(drawTopologyLinks));
  try {
    await fetchStatus(state.archScenario);
    await fetchResults();
  } catch (err) {
    els.resultsError.hidden = false;
    els.resultsErrorDetail.textContent = `Impossible d'initialiser l'interface : ${err.message}`;
  }
})();
