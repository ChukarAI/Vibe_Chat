"use strict";
const $ = (id) => document.getElementById(id);
function token() { return sessionStorage.getItem("vibe-local-token") || ""; }
async function api(path) {
  const headers = {};
  if (token()) headers["X-Vibe-Local-Token"] = token();
  const r = await fetch(path, { headers });
  if (r.status === 401) { $("token-card").hidden = false; throw new Error("unauthorized"); }
  if (!r.ok) throw new Error(path + " -> " + r.status);
  return r.json();
}
function esc(s) { return String(s ?? "—").replace(/[&<>"']/g, (c) => ({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;"}[c])); }
function pairs(el, rows) {
  el.innerHTML = rows.map(([k, v]) => `<div><div class="k">${esc(k)}</div><div class="v">${esc(v)}</div></div>`).join("");
}
async function refresh() {
  try {
    const s = await api("/api/status");
    pairs($("status"), [
      ["Loaded model", s.loaded_model || "none"],
      ["Backend", s.backend], ["Engine", s.engine],
      ["Vision / audio / video", [s.has_vision, s.has_audio, s.has_video].map((b) => b ? "yes" : "no").join(" / ")],
      ["Embeddings", s.has_embeddings ? "yes" : "no"],
      ["Idle unload", s.idle_timeout_secs + "s"],
      ["Thermal", s.thermal && s.thermal.celsius != null ? s.thermal.celsius + " °C" : "unknown"],
      ["Mode", s.lan ? "LAN (token)" : "loopback"],
    ]);
  } catch (e) { $("status").textContent = "Unavailable: " + e.message; }
  try {
    const h = await api("/api/hardware");
    const rows = Object.entries(h).filter(([, v]) => ["string", "number", "boolean"].includes(typeof v)).slice(0, 12);
    pairs($("hardware"), rows.length ? rows : [["Hardware", "no scalar fields reported"]]);
  } catch (e) { $("hardware").textContent = "Unavailable: " + e.message; }
  try {
    const g = await api("/api/grid/state");
    const nodes = (g.nodes || g.peers || g.devices || []).length;
    pairs($("grid"), [["Coordinator", g.coordinator || g.hub || "this node / unknown"], ["Nodes seen", nodes], ["State", g.state || g.role || "reported by coordinator"]]);
  } catch (e) { $("grid").textContent = "No Grid coordinator answering on this node (" + e.message + "). Start one with: vibe-local cluster --help"; }
  try {
    const a = await api("/api/activity");
    const rows = (a.entries || []).slice(0, 12).map((e) =>
      `<tr><td>${esc(e.method)}</td><td>${esc(e.path)}</td><td>${esc(e.status ?? "…")}</td><td>${esc(e.duration_ms ?? "…")} ms</td></tr>`).join("");
    $("activity").innerHTML = rows ? `<table><tr><th>Method</th><th>Path</th><th>Status</th><th>Time</th></tr>${rows}</table>` : "No requests yet.";
  } catch (e) { $("activity").textContent = "Unavailable: " + e.message; }
}
$("token-save").addEventListener("click", () => {
  sessionStorage.setItem("vibe-local-token", $("token").value.trim());
  $("token-card").hidden = true; refresh();
});
refresh();
setInterval(refresh, 10000);
