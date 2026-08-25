window.__ModuleLoader__.load({ id: "dsh-week-plan", factory: (require) => { var module = { exports: {} }; var exports = module.exports;
var __defProp = Object.defineProperty;
var __getOwnPropDesc = Object.getOwnPropertyDescriptor;
var __getOwnPropNames = Object.getOwnPropertyNames;
var __hasOwnProp = Object.prototype.hasOwnProperty;
var __export = (target, all) => {
  for (var name2 in all)
    __defProp(target, name2, { get: all[name2], enumerable: true });
};
var __copyProps = (to, from, except, desc) => {
  if (from && typeof from === "object" || typeof from === "function") {
    for (let key of __getOwnPropNames(from))
      if (!__hasOwnProp.call(to, key) && key !== except)
        __defProp(to, key, { get: () => from[key], enumerable: !(desc = __getOwnPropDesc(from, key)) || desc.enumerable });
  }
  return to;
};
var __toCommonJS = (mod) => __copyProps(__defProp({}, "__esModule", { value: true }), mod);

// src/client/index.ts
var index_exports = {};
__export(index_exports, {
  apply: () => apply,
  inject: () => inject,
  name: () => name
});
module.exports = __toCommonJS(index_exports);

// src/client/WeekView.tsx
var import_react = require("react");

// src/client/styles.ts
var WEEK_VIEW_CSS = `
.dsh-weekplan-root {
  height: 100%;
  overflow: auto;
  padding: 16px 20px;
  box-sizing: border-box;
  color: var(--dsw-text-primary, #1f2328);
  font-size: 13px;
  line-height: 1.6;
}
.dsh-weekplan-title {
  font-size: 15px;
  font-weight: 600;
  margin: 0 0 4px;
}
.dsh-weekplan-subtitle {
  color: var(--dsw-text-secondary, #57606a);
  margin: 0 0 16px;
}
.dsh-weekplan-empty {
  padding: 48px 0;
  text-align: center;
  color: var(--dsw-text-secondary, #57606a);
}
.dsh-weekplan-grid {
  display: grid;
  grid-template-columns: repeat(7, minmax(96px, 1fr));
  gap: 8px;
  margin-bottom: 20px;
}
.dsh-weekplan-day {
  border: 1px solid var(--dsw-border, #d8dee4);
  border-radius: 8px;
  padding: 8px;
  min-height: 96px;
  background: var(--dsw-bg-subtle, #f6f8fa);
}
.dsh-weekplan-day.is-today {
  border-color: var(--dsw-accent, #0969da);
}
.dsh-weekplan-dayname {
  font-weight: 600;
  margin-bottom: 6px;
}
.dsh-weekplan-event {
  border-left: 3px solid var(--dsw-accent, #0969da);
  background: var(--dsw-bg, #ffffff);
  border-radius: 4px;
  padding: 3px 6px;
  margin-bottom: 6px;
  font-size: 12px;
  box-shadow: 0 1px 2px rgba(31, 35, 40, 0.08);
}
.dsh-weekplan-event.is-rejected {
  opacity: 0.45;
  border-left-color: #6e7781;
  text-decoration: line-through;
}
.dsh-weekplan-event.is-pending {
  border-left-style: dashed;
}
.dsh-weekplan-event-task {
  font-weight: 600;
}
.dsh-weekplan-event-time {
  color: var(--dsw-text-secondary, #57606a);
}
.dsh-weekplan-section-title {
  font-size: 14px;
  font-weight: 600;
  margin: 16px 0 8px;
}
.dsh-weekplan-failure {
  border: 1px solid var(--dsw-border, #d8dee4);
  border-radius: 8px;
  padding: 8px 12px;
  margin-bottom: 8px;
  background: var(--dsw-bg-subtle, #f6f8fa);
}
.dsh-weekplan-failure-head {
  font-weight: 600;
}
.dsh-weekplan-attribution-model_error { color: #bc4c00; }
.dsh-weekplan-attribution-input_problem { color: #cf222e; }
.dsh-weekplan-attribution-rule_too_strict { color: #8250df; }
.dsh-weekplan-log {
  border: 1px solid var(--dsw-border, #d8dee4);
  border-radius: 8px;
  padding: 6px 12px;
  margin-bottom: 8px;
  background: var(--dsw-bg-subtle, #f6f8fa);
  font-family: ui-monospace, SFMono-Regular, Consolas, monospace;
  font-size: 12px;
}
.dsh-weekplan-log-row {
  padding: 2px 0;
  word-break: break-all;
}
.dsh-weekplan-log-point {
  display: inline-block;
  min-width: 72px;
  margin-right: 8px;
  font-weight: 600;
  color: var(--dsw-text-secondary, #57606a);
}
`;

// src/client/WeekView.tsx
var import_jsx_runtime = require("react/jsx-runtime");
var DAY_NAMES = ["\u5468\u4E00", "\u5468\u4E8C", "\u5468\u4E09", "\u5468\u56DB", "\u5468\u4E94", "\u5468\u516D", "\u5468\u65E5"];
var TASK_NAMES = {
  1: "\u4F9B\u5E94\u5546\u7535\u8BDD\u4F1A",
  2: "\u5BA2\u6237\u62A5\u4EF7\u5355",
  3: "\u5199\u5468\u62A5",
  4: "\u5065\u8EAB",
  5: "\u5B66\u65B0\u6846\u67B6\u6587\u6863",
  6: "\u5BA1\u9605\u5408\u540C",
  7: "\u8865\u4EA4\u62A5\u9500",
  8: "\u6574\u7406\u4E66\u623F",
  9: "\u5B66\u82F1\u8BED",
  10: "\u5988\u5988\u751F\u65E5\u51C6\u5907",
  11: "\u9879\u76EE\u65B9\u6848",
  12: "\u5927\u626B\u9664"
};
function taskName(taskId) {
  return TASK_NAMES[taskId] ?? `\u4EFB\u52A1 ${taskId}`;
}
var ATTRIBUTION_LABEL = {
  model_error: "\u6A21\u578B\u5EFA\u8BAE\u4E0D\u5408\u89C4",
  input_problem: "\u8F93\u5165\u4FE1\u606F\u4E0D\u8DB3/\u77DB\u76FE",
  rule_too_strict: "\u89C4\u5219\u8FC7\u4E25\u6392\u4E0D\u8FDB"
};
function isWeekPlanMeta(value) {
  if (value === null || typeof value !== "object") return false;
  const phase = value.phase;
  return phase === "propose" || phase === "finalize" || phase === "commit" || phase === "validate";
}
function scanBlock(block, best) {
  let current = best;
  const visit = (candidate) => {
    if ("kind" in candidate && candidate.kind === "tool-result") {
      const node = candidate;
      const name2 = node.call?.name ?? "";
      if (name2.startsWith("week_plan_") && isWeekPlanMeta(node.meta)) {
        const data = toWeekPlanData(node.meta);
        if (current === null || node.seq > current.seq) current = { seq: node.seq, data };
      }
    }
    for (const child of candidate.subCalls) visit(child);
  };
  visit(block);
  return current;
}
function toWeekPlanData(meta) {
  if (meta.phase === "validate") {
    const failures2 = meta.errors.map((error) => ({
      task_id: error.task_id,
      attempts: 0,
      attribution: error.attribution,
      evidence: "",
      last_error: error.messages.join("; ")
    }));
    return { queue: [], failures: failures2, summary: `\u6A21\u578B\u5EFA\u8BAE\u6821\u9A8C\uFF1A${meta.ok ? "\u901A\u8FC7" : `${meta.errors.length} \u6761\u6709\u8BEF`}` };
  }
  const failures = meta.failures;
  let queue = [];
  if (meta.phase === "propose") {
    queue = (meta.pending ?? []).map((entry) => ({ ...entry, status: "pending" }));
  } else if (Array.isArray(meta.queue) && meta.queue.length > 0) {
    queue = meta.queue;
  } else {
    const confirmed2 = new Set((meta.schedule ?? []).map((entry) => entry.task_id));
    const decided = new Map((meta.decisions ?? []).map((decision) => [decision.task_id, decision.decision]));
    const pending = meta.pending ?? [];
    queue = pending.map((entry) => ({
      ...entry,
      status: confirmed2.has(entry.task_id) ? "confirmed" : decided.get(entry.task_id) ?? "undecided"
    }));
  }
  const confirmed = queue.filter((entry) => entry.status === "confirmed").length;
  const stats = meta.stats ?? {};
  const calls = typeof stats.total_calls === "number" ? stats.total_calls : void 0;
  const rerunIds = Array.isArray(stats.rerun_task_ids) ? stats.rerun_task_ids : void 0;
  const runLog = Array.isArray(meta.run_log) ? meta.run_log : [];
  const extras = [];
  if (calls !== void 0) extras.push(`\u5F15\u64CE\u8C03\u7528 ${calls} \u6B21`);
  if (rerunIds !== void 0 && rerunIds.length > 0) extras.push(`\u4EC5\u91CD\u8DD1 ${rerunIds.join(",")}`);
  const summary = (meta.phase === "propose" ? `\u5F85\u786E\u8BA4 ${queue.length} \u6761 \xB7 \u5931\u8D25 ${failures.length} \u6761` : `\u5DF2\u786E\u8BA4 ${confirmed} \u6761 \xB7 \u62D2\u7EDD ${queue.filter((entry) => entry.status === "rejected").length} \u6761 \xB7 \u5931\u8D25 ${failures.length} \u6761`) + (extras.length > 0 ? ` \xB7 ${extras.join(" \xB7 ")}` : "");
  return { queue, failures, summary, calls, rerunIds, runLog };
}
function collect(snapshot) {
  let best = null;
  for (const node of snapshot.chat.nodes.values()) {
    if (node.kind !== "tool-call") continue;
    const root = node.data.root;
    if (root === void 0) continue;
    best = scanBlock(root, best);
  }
  return best === null ? null : best.data;
}
function toDateKey(date) {
  const y = date.getFullYear();
  const m = String(date.getMonth() + 1).padStart(2, "0");
  const d = String(date.getDate()).padStart(2, "0");
  return `${y}-${m}-${d}`;
}
function mondayOf(date) {
  const parsed = /* @__PURE__ */ new Date(`${date}T00:00:00`);
  if (Number.isNaN(parsed.getTime())) return date;
  const day = (parsed.getDay() + 6) % 7;
  parsed.setDate(parsed.getDate() - day);
  return toDateKey(parsed);
}
function addDays(date, delta) {
  const parsed = /* @__PURE__ */ new Date(`${date}T00:00:00`);
  parsed.setDate(parsed.getDate() + delta);
  return toDateKey(parsed);
}
function todayKey() {
  return toDateKey(/* @__PURE__ */ new Date());
}
function WeekView({ useSession }) {
  (0, import_react.useEffect)(() => {
    if (document.querySelector("style[data-dsh-weekplan]") !== null) return;
    const tag = document.createElement("style");
    tag.dataset.dshWeekplan = "1";
    tag.textContent = WEEK_VIEW_CSS;
    document.head.appendChild(tag);
  }, []);
  const data = useSession((snapshot) => collect(snapshot));
  const days = (0, import_react.useMemo)(() => {
    const dates = data?.queue.map((entry) => entry.date).filter((date) => typeof date === "string") ?? [];
    if (dates.length === 0) return null;
    const start = mondayOf(dates.slice().sort()[0]);
    return DAY_NAMES.map((name2, index) => ({ name: name2, date: addDays(start, index) }));
  }, [data]);
  if (data === null) {
    return /* @__PURE__ */ (0, import_jsx_runtime.jsx)("div", { className: "dsh-weekplan-root", children: /* @__PURE__ */ (0, import_jsx_runtime.jsx)("div", { className: "dsh-weekplan-empty", children: "\u8FD8\u6CA1\u6709\u6392\u671F\u7ED3\u679C\u3002\u5728\u5BF9\u8BDD\u4E2D\u8BA9\u6A21\u578B\u8C03\u7528\u300C\u5468\u8BA1\u5212\u300D\u5DE5\u5177\u751F\u6210\u6392\u671F\uFF0C \u751F\u6210\u540E\u8FD9\u91CC\u4F1A\u663E\u793A\u5468\u5386\u89C6\u56FE\u4E0E\u5931\u8D25\u770B\u677F\u3002" }) });
  }
  const byDate = /* @__PURE__ */ new Map();
  for (const entry of data.queue) {
    const list = byDate.get(entry.date) ?? [];
    list.push(entry);
    byDate.set(entry.date, list);
  }
  return /* @__PURE__ */ (0, import_jsx_runtime.jsxs)("div", { className: "dsh-weekplan-root", children: [
    /* @__PURE__ */ (0, import_jsx_runtime.jsx)("h2", { className: "dsh-weekplan-title", children: "\u5468\u8BA1\u5212" }),
    /* @__PURE__ */ (0, import_jsx_runtime.jsx)("p", { className: "dsh-weekplan-subtitle", children: data.summary }),
    days !== null && /* @__PURE__ */ (0, import_jsx_runtime.jsx)("div", { className: "dsh-weekplan-grid", children: days.map((day) => /* @__PURE__ */ (0, import_jsx_runtime.jsxs)("div", { className: `dsh-weekplan-day${day.date === todayKey() ? " is-today" : ""}`, children: [
      /* @__PURE__ */ (0, import_jsx_runtime.jsxs)("div", { className: "dsh-weekplan-dayname", children: [
        day.name,
        " ",
        day.date.slice(5)
      ] }),
      (byDate.get(day.date) ?? []).map((entry) => /* @__PURE__ */ (0, import_jsx_runtime.jsxs)("div", { className: `dsh-weekplan-event is-${entry.status}`, children: [
        /* @__PURE__ */ (0, import_jsx_runtime.jsxs)("div", { className: "dsh-weekplan-event-task", title: entry.task_name ?? `\u4EFB\u52A1 ${entry.task_id}`, children: [
          entry.task_name ?? taskName(entry.task_id),
          " \xB7 ",
          entry.priority
        ] }),
        /* @__PURE__ */ (0, import_jsx_runtime.jsxs)("div", { className: "dsh-weekplan-event-time", children: [
          entry.start_time,
          "\u2013",
          entry.end_time
        ] })
      ] }, entry.task_id))
    ] }, day.date)) }),
    /* @__PURE__ */ (0, import_jsx_runtime.jsxs)("h3", { className: "dsh-weekplan-section-title", children: [
      "\u5931\u8D25\u4EFB\u52A1\uFF08",
      data.failures.length,
      "\uFF09"
    ] }),
    data.failures.length === 0 ? /* @__PURE__ */ (0, import_jsx_runtime.jsx)("div", { className: "dsh-weekplan-empty", children: "\u6CA1\u6709\u5931\u8D25\u4EFB\u52A1\u3002" }) : data.failures.map((failure) => /* @__PURE__ */ (0, import_jsx_runtime.jsxs)("div", { className: "dsh-weekplan-failure", children: [
      /* @__PURE__ */ (0, import_jsx_runtime.jsxs)("div", { className: "dsh-weekplan-failure-head", children: [
        "\u4EFB\u52A1 ",
        failure.task_id,
        " \xB7",
        /* @__PURE__ */ (0, import_jsx_runtime.jsxs)("span", { className: `dsh-weekplan-attribution-${failure.attribution}`, children: [
          " ",
          ATTRIBUTION_LABEL[failure.attribution] ?? failure.attribution
        ] }),
        " ",
        "\xB7 \u5C1D\u8BD5 ",
        failure.attempts,
        " \u6B21"
      ] }),
      /* @__PURE__ */ (0, import_jsx_runtime.jsx)("div", { children: failure.last_error }),
      failure.evidence !== "" && /* @__PURE__ */ (0, import_jsx_runtime.jsxs)("div", { className: "dsh-weekplan-evidence", children: [
        "\u539F\u6587\uFF1A",
        failure.evidence
      ] })
    ] }, failure.task_id)),
    data.runLog.length > 0 && /* @__PURE__ */ (0, import_jsx_runtime.jsxs)(import_jsx_runtime.Fragment, { children: [
      /* @__PURE__ */ (0, import_jsx_runtime.jsxs)("h3", { className: "dsh-weekplan-section-title", children: [
        "\u8FD0\u884C\u65E5\u5FD7\uFF08",
        data.runLog.length,
        "\uFF09"
      ] }),
      /* @__PURE__ */ (0, import_jsx_runtime.jsx)("div", { className: "dsh-weekplan-log", children: data.runLog.map((entry, index) => /* @__PURE__ */ (0, import_jsx_runtime.jsxs)("div", { className: "dsh-weekplan-log-row", children: [
        /* @__PURE__ */ (0, import_jsx_runtime.jsx)("span", { className: "dsh-weekplan-log-point", children: entry.point }),
        /* @__PURE__ */ (0, import_jsx_runtime.jsx)("span", { children: entry.message })
      ] }, index)) })
    ] })
  ] });
}

// src/client/index.ts
var name = "week-plan";
var inject = ["slots"];
function apply(ctx) {
  ctx.slots.inject("conversation.view", () => ctx.slots.register(
    { name: "conversation.view", id: "week-plan", label: "\u5468\u8BA1\u5212" },
    WeekView
  ));
}
return module.exports; } });
