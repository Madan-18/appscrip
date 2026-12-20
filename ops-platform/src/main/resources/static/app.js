const CACHE_KEY = "ops_platform_snapshot_v1";
const state = {
  devices: [],
  events: [],
  incidents: [],
  rules: [],
  activity: [],
  evaluations: [],
  notifications: [],
  stats: null,
  lastSync: null,
  eventSource: null,
  reconnectTimer: null,
  pollTimer: null
};

const $ = (id) => document.getElementById(id);

function escapeHtml(value) {
  if (value === null || value === undefined) return "";
  return String(value)
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;");
}

function fmtTime(iso) {
  if (!iso) return "—";
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return iso;
  return d.toLocaleTimeString([], { hour12: false }) + " " + d.toLocaleDateString([], { month: "short", day: "numeric" });
}

function saveCache() {
  try {
    localStorage.setItem(CACHE_KEY, JSON.stringify({
      devices: state.devices,
      events: state.events.slice(0, 60),
      incidents: state.incidents.slice(0, 60),
      rules: state.rules,
      activity: state.activity.slice(0, 50),
      stats: state.stats,
      lastSync: state.lastSync
    }));
  } catch (_) {}
}

function loadCache() {
  try {
    const raw = localStorage.getItem(CACHE_KEY);
    if (!raw) return;
    const cached = JSON.parse(raw);
    state.devices = cached.devices || [];
    state.events = cached.events || [];
    state.incidents = cached.incidents || [];
    state.rules = cached.rules || [];
    state.activity = cached.activity || [];
    state.stats = cached.stats || null;
    state.lastSync = cached.lastSync || null;
    renderAll();
  } catch (_) {}
}

function setConnectionStatus(mode) {
  const badge = $("connBadge");
  const label = $("connLabel");
  const banner = $("offlineBanner");
  badge.className = "conn-badge " + mode;
  label.textContent = mode.toUpperCase();
  if (mode === "live") {
    banner.classList.add("hidden");
  } else {
    banner.classList.remove("hidden");
    $("lastSyncText").textContent = state.lastSync ? `(Last sync: ${fmtTime(state.lastSync)})` : "";
  }
}

async function fetchJson(url, options) {
  const res = await fetch(url, options);
  if (!res.ok) {
    const text = await res.text();
    throw new Error(`HTTP ${res.status}: ${text}`);
  }
  if (res.status === 204) return null;
  return res.json();
}

async function refreshAll() {
  try {
    const incState = $("incidentStateFilter").value;
    const incUrl = incState ? `/api/v1/incidents?state=${encodeURIComponent(incState)}&limit=100` : "/api/v1/incidents?limit=100";
    const [stats, devices, events, incidents, rules, activity, notifications] = await Promise.all([
      fetchJson("/api/v1/stats"),
      fetchJson("/api/v1/devices"),
      fetchJson("/api/v1/events?limit=60"),
      fetchJson(incUrl),
      fetchJson("/api/v1/rules"),
      fetchJson("/api/v1/activity?limit=50"),
      fetchJson("/api/v1/notifications?limit=60")
    ]);
    state.stats = stats;
    state.devices = devices;
    state.events = events;
    state.incidents = incidents;
    state.rules = rules;
    state.activity = activity;
    state.notifications = notifications;
    state.lastSync = new Date().toISOString();
    saveCache();
    renderAll();
    if ($("tab-evaluations").classList.contains("active")) {
      await loadEvaluations();
    }
  } catch (err) {
    console.warn("Refresh failed:", err);
    setConnectionStatus("offline");
  }
}

async function loadEvaluations() {
  const deviceId = $("evalDeviceFilter").value.trim();
  const eventId = $("evalEventFilter").value.trim();
  const params = new URLSearchParams({ limit: "80" });
  if (deviceId) params.set("deviceId", deviceId);
  if (eventId) params.set("eventId", eventId);
  try {
    state.evaluations = await fetchJson(`/api/v1/evaluations?${params.toString()}`);
    renderEvaluations();
  } catch (err) {
    console.warn("Evaluation load failed:", err);
  }
}

function connectSse() {
  if (state.eventSource) {
    state.eventSource.close();
  }
  setConnectionStatus("connecting");
  const es = new EventSource("/api/v1/stream");
  state.eventSource = es;

  es.addEventListener("connected", () => {
    setConnectionStatus("live");
    refreshAll();
  });

  es.addEventListener("event", (msg) => {
    try {
      const evt = JSON.parse(msg.data);
      state.events = [evt, ...state.events.filter((e) => e.eventId !== evt.eventId)].slice(0, 80);
      renderEvents();
      refreshStatsQuietly();
    } catch (_) {}
  });

  es.addEventListener("device", (msg) => {
    try {
      const dev = JSON.parse(msg.data);
      const idx = state.devices.findIndex((d) => d.deviceId === dev.deviceId);
      if (idx >= 0) state.devices[idx] = dev;
      else state.devices.push(dev);
      state.devices.sort((a, b) => a.deviceId.localeCompare(b.deviceId));
      renderDevices();
    } catch (_) {}
  });

  es.addEventListener("incident", (msg) => {
    try {
      const inc = JSON.parse(msg.data);
      const idx = state.incidents.findIndex((i) => i.id === inc.id);
      if (idx >= 0) state.incidents[idx] = inc;
      else state.incidents.unshift(inc);
      renderIncidents();
      refreshStatsQuietly();
    } catch (_) {}
  });

  es.addEventListener("activity", (msg) => {
    try {
      const item = JSON.parse(msg.data);
      state.activity = [item, ...state.activity].slice(0, 60);
      renderActivity();
    } catch (_) {}
  });

  es.addEventListener("ping", () => setConnectionStatus("live"));

  es.onerror = () => {
    es.close();
    setConnectionStatus("offline");
    clearTimeout(state.reconnectTimer);
    state.reconnectTimer = setTimeout(connectSse, 3000);
  };
}

async function refreshStatsQuietly() {
  try {
    state.stats = await fetchJson("/api/v1/stats");
    renderStats();
  } catch (_) {}
}

function renderAll() {
  renderStats();
  renderDevices();
  renderEvents();
  renderIncidents();
  renderRules();
  renderActivity();
  renderNotifications();
  renderEvaluations();
}

function renderStats() {
  const s = state.stats;
  if (!s) return;
  $("kpiOnline").textContent = `${s.onlineDevices} / ${s.totalDevices}`;
  $("kpiOfflineMeta").textContent = `${s.offlineDevices} offline · ${s.unknownDevices} unknown`;

  const activeInc = s.openIncidents + s.acknowledgedIncidents;
  $("kpiActiveIncidents").textContent = activeInc;
  $("kpiIncidentMeta").textContent = `${s.openIncidents} open · ${s.acknowledgedIncidents} ack · ${s.resolvedIncidents} resolved`;
  $("tabIncidentCount").textContent = activeInc;

  $("kpiEventsMin").textContent = s.eventsLastMinute;
  $("kpiEventsTotal").textContent = `${s.totalEvents} total · ${s.outOfOrderEvents} out-of-order`;

  $("kpiDupInvalid").textContent = `${s.duplicateEventsRejected} / ${s.invalidEventsRejected}`;
  $("kpiRateLimit").textContent = `${s.rateLimitedRequests} rate-limited`;

  $("kpiQueue").textContent = s.activeQueueDepth;
  $("kpiPipelineMeta").textContent = `${s.pendingEvents} pending · ${s.failedEvents} retrying · ${s.deadLetterEvents} DLQ`;

  $("kpiNotifications").textContent = s.sentNotifications;
  $("kpiNotifyMeta").textContent = `${s.pendingNotifications} queued · ${s.retryingNotifications} retrying · ${s.deadLetterNotifications} DLQ`;

  const badge = $("outageBadge");
  const btn = $("toggleOutageBtn");
  if (s.notificationOutageSimulated) {
    badge.className = "badge badge-offline";
    badge.textContent = "OUTAGE SIMULATED";
    btn.textContent = "Restore Provider";
  } else {
    badge.className = "badge badge-online";
    badge.textContent = "PROVIDER HEALTHY";
    btn.textContent = "Simulate Outage";
  }
}

function renderDevices() {
  $("deviceCountLabel").textContent = `${state.devices.length} devices`;
  const rows = state.devices.map((d) => `
    <tr>
      <td><strong>${escapeHtml(d.name)}</strong><div class="mono muted">${escapeHtml(d.deviceId)}</div></td>
      <td>${escapeHtml(d.location)}</td>
      <td><span class="badge badge-${d.status.toLowerCase()}">${escapeHtml(d.status)}</span></td>
      <td class="mono">${fmtTime(d.lastEventAt)}<div class="muted">${escapeHtml(d.lastEventType || "—")}</div></td>
      <td>${d.totalEvents}</td>
    </tr>
  `).join("");
  $("devicesTableBody").innerHTML = rows || `<tr><td colspan="5" class="muted">No devices registered yet.</td></tr>`;
}

function renderEvents() {
  const devFilter = $("eventDeviceFilter").value.trim().toLowerCase();
  const typeFilter = $("eventTypeFilter").value.trim().toLowerCase();
  const filtered = state.events.filter((e) =>
    (!devFilter || e.deviceId.toLowerCase().includes(devFilter)) &&
    (!typeFilter || e.type.toLowerCase().includes(typeFilter))
  );
  const rows = filtered.map((e) => `
    <tr>
      <td class="mono">${escapeHtml(e.eventId)}</td>
      <td class="mono">${escapeHtml(e.deviceId)}</td>
      <td>${escapeHtml(e.type)}</td>
      <td class="mono">${fmtTime(e.occurredAt)}</td>
      <td>
        <span class="badge badge-${e.processingStatus.toLowerCase()}">${escapeHtml(e.processingStatus)}</span>
        ${e.outOfOrder ? '<span class="badge badge-outoforder">OUT_OF_ORDER</span>' : ""}
        ${e.delayed ? '<span class="badge badge-warning">DELAYED</span>' : ""}
      </td>
      <td class="mono payload-cell">${escapeHtml(JSON.stringify(e.payload))}</td>
    </tr>
  `).join("");
  $("eventsTableBody").innerHTML = rows || `<tr><td colspan="6" class="muted">No matching events yet.</td></tr>`;
}

function renderIncidents() {
  const filterState = $("incidentStateFilter").value;
  const filtered = state.incidents.filter((i) => !filterState || i.state === filterState);
  const rows = filtered.map((i) => `
    <tr>
      <td class="mono">#${i.id}</td>
      <td><span class="badge badge-${i.severity.toLowerCase()}">${escapeHtml(i.severity)}</span></td>
      <td><span class="badge badge-${i.state.toLowerCase()}">${escapeHtml(i.state)}</span></td>
      <td class="mono">${escapeHtml(i.deviceId)}</td>
      <td>${escapeHtml(i.title)}</td>
      <td>${i.occurrenceCount}</td>
      <td class="mono">${fmtTime(i.lastTriggeredAt)}</td>
      <td>
        <button class="btn btn-small btn-secondary" onclick="openIncidentDetail(${i.id})">Inspect</button>
        ${i.state === "OPEN" ? `<button class="btn btn-small btn-primary" onclick="ackIncident(${i.id})">Ack</button>` : ""}
        ${i.state !== "RESOLVED" ? `<button class="btn btn-small btn-success" onclick="resolveIncident(${i.id})">Resolve</button>` : ""}
      </td>
    </tr>
  `).join("");
  $("incidentsTableBody").innerHTML = rows || `<tr><td colspan="8" class="muted">No incidents found.</td></tr>`;
}

function renderRules() {
  const rows = state.rules.map((r) => {
    let cond = "—";
    if (r.ruleType === "THRESHOLD") cond = `${r.eventType || "*"}: ${r.payloadField} ${r.operator} ${r.thresholdValue}`;
    else if (r.ruleType === "EVENT_TYPE") cond = `eventType == ${r.eventType}`;
    else if (r.ruleType === "HEARTBEAT_TIMEOUT") cond = `silent > ${r.timeoutSeconds}s`;
    return `
      <tr>
        <td><strong>${escapeHtml(r.name)}</strong><div class="muted">${escapeHtml(r.notifyChannel)}</div></td>
        <td>${escapeHtml(r.ruleType)}</td>
        <td class="mono">${escapeHtml(cond)}</td>
        <td><span class="badge badge-${r.severity.toLowerCase()}">${escapeHtml(r.severity)}</span></td>
        <td><button class="btn btn-small ${r.enabled ? "btn-success" : "btn-secondary"}" onclick="toggleRule(${r.id}, ${!r.enabled})">${r.enabled ? "ON" : "OFF"}</button></td>
        <td><button class="btn btn-small btn-danger" onclick="deleteRule(${r.id})">Delete</button></td>
      </tr>
    `;
  }).join("");
  $("rulesTableBody").innerHTML = rows || `<tr><td colspan="6" class="muted">No rules configured.</td></tr>`;
}

function renderActivity() {
  const html = state.activity.map((a) => `
    <li>
      <span class="activity-time">${fmtTime(a.createdAt)}</span>
      <span class="badge badge-${a.level.toLowerCase()}">${escapeHtml(a.category)}</span>
      ${escapeHtml(a.message)}
    </li>
  `).join("");
  $("activityList").innerHTML = html || `<li class="muted">No recent activity.</li>`;
}

function renderEvaluations() {
  const rows = state.evaluations.map((ev) => `
    <tr>
      <td class="mono">${fmtTime(ev.evaluatedAt)}</td>
      <td>${escapeHtml(ev.ruleName)}</td>
      <td class="mono">${escapeHtml(ev.deviceId)}</td>
      <td class="mono">${escapeHtml(ev.eventId || "heartbeat")}</td>
      <td><span class="badge badge-${ev.outcome.toLowerCase().includes("created") ? "open" : ev.outcome.toLowerCase().includes("error") ? "error" : "info"}">${escapeHtml(ev.outcome)}</span></td>
      <td>${escapeHtml(ev.reason)}</td>
    </tr>
  `).join("");
  $("evaluationsTableBody").innerHTML = rows || `<tr><td colspan="6" class="muted">No rule evaluations loaded.</td></tr>`;
}

function renderNotifications() {
  const rows = state.notifications.map((n) => `
    <tr>
      <td class="mono">#${n.id}</td>
      <td class="mono">#${n.incidentId}</td>
      <td>${escapeHtml(n.channel)}</td>
      <td><span class="badge badge-${n.status.toLowerCase()}">${escapeHtml(n.status)}</span></td>
      <td>${n.attemptCount}</td>
      <td class="payload-cell muted">${escapeHtml(n.lastError || "—")}</td>
      <td class="mono">${n.sentAt ? fmtTime(n.sentAt) : fmtTime(n.nextRetryAt)}</td>
      <td>${n.status !== "SENT" ? `<button class="btn btn-small btn-secondary" onclick="retryNotification(${n.id})">Retry</button>` : "—"}</td>
    </tr>
  `).join("");
  $("notificationsTableBody").innerHTML = rows || `<tr><td colspan="8" class="muted">No notifications queued yet.</td></tr>`;
}

async function openIncidentDetail(id) {
  try {
    const detail = await fetchJson(`/api/v1/incidents/${id}`);
    const inc = detail.incident;
    $("modalTitle").textContent = `Incident #${inc.id} — ${inc.title}`;
    const eventsHtml = detail.associatedEvents.map((e) => `
      <tr>
        <td class="mono">${escapeHtml(e.eventId)}</td>
        <td class="mono">${fmtTime(e.occurredAt)}</td>
        <td>${escapeHtml(e.type)}</td>
        <td class="mono payload-cell">${escapeHtml(JSON.stringify(e.payload))}</td>
      </tr>
    `).join("") || `<tr><td colspan="4" class="muted">Triggered by heartbeat timeout (no single event).</td></tr>`;

    const notifyHtml = detail.notifications.map((n) => `
      <tr>
        <td class="mono">#${n.id}</td>
        <td>${escapeHtml(n.channel)}</td>
        <td><span class="badge badge-${n.status.toLowerCase()}">${escapeHtml(n.status)}</span></td>
        <td>${n.attemptCount}</td>
        <td>${escapeHtml(n.lastError || "—")}</td>
      </tr>
    `).join("") || `<tr><td colspan="5" class="muted">No notifications recorded.</td></tr>`;

    $("modalBody").innerHTML = `
      <p>
        <span class="badge badge-${inc.severity.toLowerCase()}">${escapeHtml(inc.severity)}</span>
        <span class="badge badge-${inc.state.toLowerCase()}">${escapeHtml(inc.state)}</span>
        <strong>Device:</strong> <span class="mono">${escapeHtml(inc.deviceId)}</span> ·
        <strong>Occurrences:</strong> ${inc.occurrenceCount}
      </p>
      <p class="muted">${escapeHtml(inc.summary || "")}</p>
      <p class="muted">Opened: ${fmtTime(inc.openedAt)} · Last Triggered: ${fmtTime(inc.lastTriggeredAt)}
        ${inc.acknowledgedBy ? ` · Acked by ${escapeHtml(inc.acknowledgedBy)} (${fmtTime(inc.acknowledgedAt)})` : ""}
        ${inc.resolvedBy ? ` · Resolved by ${escapeHtml(inc.resolvedBy)} (${fmtTime(inc.resolvedAt)})` : ""}
      </p>
      <h3>Associated Events</h3>
      <div class="table-wrap"><table><thead><tr><th>Event ID</th><th>Occurred At</th><th>Type</th><th>Payload</th></tr></thead><tbody>${eventsHtml}</tbody></table></div>
      <h3 class="mt-16">Notifications</h3>
      <div class="table-wrap"><table><thead><tr><th>ID</th><th>Channel</th><th>Status</th><th>Attempts</th><th>Last Error</th></tr></thead><tbody>${notifyHtml}</tbody></table></div>
    `;
    $("incidentModal").classList.remove("hidden");
  } catch (err) {
    alert("Failed to load incident details: " + err.message);
  }
}

async function ackIncident(id) {
  await fetchJson(`/api/v1/incidents/${id}/acknowledge`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ operator: "dashboard-operator" })
  });
  await refreshAll();
}

async function resolveIncident(id) {
  const note = prompt("Resolution note (optional):", "Verified and resolved via dashboard");
  if (note === null) return;
  await fetchJson(`/api/v1/incidents/${id}/resolve`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ operator: "dashboard-operator", note })
  });
  await refreshAll();
}

async function toggleRule(id, enabled) {
  await fetchJson(`/api/v1/rules/${id}/enabled?enabled=${enabled}`, { method: "PATCH" });
  await refreshAll();
}

async function deleteRule(id) {
  if (!confirm("Delete this rule?")) return;
  await fetchJson(`/api/v1/rules/${id}`, { method: "DELETE" });
  await refreshAll();
}

async function retryNotification(id) {
  await fetchJson(`/api/v1/notifications/${id}/retry`, { method: "POST" });
  await refreshAll();
}

function wireEvents() {
  document.querySelectorAll(".tab").forEach((tab) => {
    tab.addEventListener("click", () => {
      document.querySelectorAll(".tab").forEach((t) => t.classList.remove("active"));
      document.querySelectorAll(".tab-panel").forEach((p) => p.classList.remove("active"));
      tab.classList.add("active");
      $("tab-" + tab.dataset.tab).classList.add("active");
      if (tab.dataset.tab === "evaluations") loadEvaluations();
    });
  });

  $("refreshBtn").addEventListener("click", refreshAll);
  $("incidentStateFilter").addEventListener("change", refreshAll);
  $("eventDeviceFilter").addEventListener("input", renderEvents);
  $("eventTypeFilter").addEventListener("input", renderEvents);
  $("clearEventFilterBtn").addEventListener("click", () => {
    $("eventDeviceFilter").value = "";
    $("eventTypeFilter").value = "";
    renderEvents();
  });

  $("applyEvalFilterBtn").addEventListener("click", loadEvaluations);
  $("closeModalBtn").addEventListener("click", () => $("incidentModal").classList.add("hidden"));
  $("injectEventBtn").addEventListener("click", () => {
    $("injectResult").textContent = "";
    $("injectModal").classList.remove("hidden");
  });
  $("closeInjectModalBtn").addEventListener("click", () => $("injectModal").classList.add("hidden"));

  $("toggleOutageBtn").addEventListener("click", async () => {
    const next = !(state.stats && state.stats.notificationOutageSimulated);
    await fetchJson(`/api/v1/notifications/simulate-outage?enabled=${next}`, { method: "POST" });
    await refreshAll();
  });

  $("ruleTypeSelect").addEventListener("change", (e) => {
    const type = e.target.value;
    $("thresholdFields").classList.toggle("hidden", type !== "THRESHOLD");
    $("timeoutFields").classList.toggle("hidden", type !== "HEARTBEAT_TIMEOUT");
  });

  $("createRuleForm").addEventListener("submit", async (e) => {
    e.preventDefault();
    const f = new FormData(e.target);
    const ruleType = f.get("ruleType");
    const body = {
      name: f.get("name"),
      ruleType,
      severity: f.get("severity"),
      eventType: f.get("eventType") || null,
      targetDeviceId: f.get("targetDeviceId") || null,
      cooldownSeconds: Number(f.get("cooldownSeconds") || 60),
      notifyChannel: f.get("notifyChannel") || "ops-oncall",
      enabled: true
    };
    if (ruleType === "THRESHOLD") {
      body.payloadField = f.get("payloadField");
      body.operator = f.get("operator");
      body.thresholdValue = Number(f.get("thresholdValue"));
    } else if (ruleType === "HEARTBEAT_TIMEOUT") {
      body.timeoutSeconds = Number(f.get("timeoutSeconds"));
    }
    try {
      await fetchJson("/api/v1/rules", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(body)
      });
      e.target.reset();
      await refreshAll();
    } catch (err) {
      alert("Failed to create rule: " + err.message);
    }
  });

  $("injectEventForm").addEventListener("submit", async (e) => {
    e.preventDefault();
    const f = new FormData(e.target);
    const delayed = f.get("delayed") === "on";
    const simulateFailure = f.get("simulateFailure") === "on";
    const ts = new Date(Date.now() - (delayed ? 120000 : 0)).toISOString();
    const payload = { temperature: Number(f.get("temperature")) };
    if (simulateFailure) payload._simulateFailure = true;

    const eventBody = {
      eventId: "ui-" + Date.now() + "-" + Math.floor(Math.random() * 1000),
      deviceId: f.get("deviceId"),
      type: f.get("type"),
      timestamp: ts,
      payload
    };
    try {
      const res = await fetchJson("/api/v1/events", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(eventBody)
      });
      $("injectResult").textContent = `Status: ${res.status} — ${res.message}`;
      setTimeout(refreshAll, 350);
    } catch (err) {
      $("injectResult").textContent = "Error: " + err.message;
    }
  });
}

window.openIncidentDetail = openIncidentDetail;
window.ackIncident = ackIncident;
window.resolveIncident = resolveIncident;
window.toggleRule = toggleRule;
window.deleteRule = deleteRule;
window.retryNotification = retryNotification;

loadCache();
wireEvents();
refreshAll();
connectSse();
state.pollTimer = setInterval(refreshAll, 15000);
