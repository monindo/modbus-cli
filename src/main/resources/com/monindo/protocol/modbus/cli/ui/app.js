"use strict";

// Every text from the server goes into the page with textContent: device texts are data.
const $ = id => document.getElementById(id);
let info = { points: [], readOnly: null };
let busy = false;

async function post(path, body) {
  const response = await fetch(path, {
    method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body)
  });
  const type = response.headers.get("Content-Type") || "";
  if (!type.startsWith("application/json")) {
    throw new Error(await response.text());
  }
  return response.json();
}

function say(text) {
  $("message").textContent = text || "";
}

async function run(tool, args) {
  say("Reading…");
  const answer = await post("/api/call", { tool, arguments: args });
  say(answer.error);
  return answer.result;
}

function unit() {
  return Number($("unit").value);
}

function cell(row, text, className) {
  const td = row.insertCell();
  td.textContent = text;
  if (className) td.className = className;
  return td;
}

function writeButton(row, target, unitId) {
  const td = cell(row, "");
  if (info.readOnly !== null) return;
  const button = document.createElement("button");
  button.textContent = "Write";
  button.addEventListener("click", () => guard(() => write(target, unitId)));
  td.appendChild(button);
}

function ask(title, text, withValue) {
  const dialog = $("ask");
  $("ask-title").textContent = title;
  $("ask-text").textContent = text;
  $("ask-value-label").hidden = !withValue;
  $("ask-value").value = "";
  $("ask-ok").textContent = withValue ? "Continue" : "Send";
  dialog.returnValue = "cancel";
  dialog.showModal();
  return new Promise(resolve => dialog.addEventListener("close",
    () => resolve(dialog.returnValue === "ok" ? $("ask-value").value || true : null), { once: true }));
}

async function write(target, unitId) {
  const value = await ask("Write " + target, "Unit " + unitId, true);
  if (typeof value !== "string") return;
  const plan = await post("/api/plan", { point: target, value, unit: unitId });
  if (!plan.plan) {
    say(plan.error || "Nothing to send.");
    return;
  }
  if (await ask("Confirm the change", plan.question, false) === null) {
    await post("/api/cancel", { plan: plan.plan });
    say("Not sent.");
    return;
  }
  const answer = await post("/api/send", { plan: plan.plan });
  say(answer.error || "Sent.");
}

function show(value) {
  return value === null || value === undefined ? "—" : String(value);
}

async function readPoints() {
  const values = new Map();
  const units = [...new Set(info.points.map(p => p.unit))];
  for (const u of units) {
    const names = info.points.filter(p => p.unit === u).map(p => p.name);
    const result = await run("read", { points: names, unit: u });
    for (const v of (result ? result.values : [])) {
      values.set(v.point, v.error || (show(v.value) + (v.measure ? " " + v.measure : "")));
    }
  }
  const body = $("points");
  body.textContent = "";
  for (const p of info.points) {
    const row = body.insertRow();
    cell(row, p.name);
    cell(row, p.unit);
    cell(row, p.table + ":" + p.address);
    cell(row, values.get(p.name) || "—", "value");
    if (p.writable) writeButton(row, p.name, p.unit); else cell(row, "");
  }
}

async function readRange() {
  const table = $("table").value;
  const u = unit();
  const result = await run("dump", { table, unit: u, from: Number($("from").value), count: Number($("count").value) });
  const body = $("range");
  body.textContent = "";
  for (const [address, value] of (result ? result.items : [])) {
    const row = body.insertRow();
    cell(row, table + ":" + address);
    cell(row, show(value), "value");
    if (table === "hr" || table === "coil") writeButton(row, table + ":" + address, u); else cell(row, "");
  }
  for (const e of (result ? result.errors : [])) {
    const row = body.insertRow();
    cell(row, table + ":" + e.address + " (" + e.count + ")");
    cell(row, e.error, "value");
    cell(row, "");
  }
}

async function text(element, tool, args) {
  const result = await run(tool, args);
  $(element).textContent = result ? JSON.stringify(result, null, 2) : "";
}

// One action at a time: the server answers one request at a time.
async function guard(action) {
  if (busy) return;
  busy = true;
  try {
    await action();
  } catch (e) {
    say(e.message);
  } finally {
    busy = false;
  }
}

async function start() {
  info = await (await fetch("/api/info")).json();
  $("info").textContent = (info.site ? "Site " + info.site + " · " : "") + info.target
    + (info.readOnly ? " · read-only: " + info.readOnly : "") + " · " + info.version;
  $("identify").addEventListener("click", () => guard(() => text("device", "identify", { unit: unit() })));
  $("doctor").addEventListener("click", () => guard(() => text("device", "doctor", { unit: unit() })));
  $("scan").addEventListener("click", () => guard(() => text("device", "scan_units", { units: $("units").value })));
  $("dump").addEventListener("click", () => guard(readRange));
  $("audit").addEventListener("click", () => guard(() => text("trail", "audit_log", { last: 20 })));
  if (info.points.length > 0) {
    $("map").hidden = false;
    $("refresh").addEventListener("click", () => guard(readPoints));
    setInterval(() => { if ($("follow").checked && !$("ask").open) guard(readPoints); }, 2000);
    await readPoints();
  }
}

guard(start);
