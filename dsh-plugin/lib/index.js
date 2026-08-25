// src/index.ts
import { defineTool } from "@deepseek-ai/dsh-tools";
import "@deepseek-ai/dsh-user-questions";

// src/jar.ts
import { execFile } from "node:child_process";
import { existsSync } from "node:fs";
import { promisify } from "node:util";
import { fileURLToPath } from "node:url";
var execFileAsync = promisify(execFile);
var JAR_PATH = process.env.DSH_PLANNER_JAR ?? fileURLToPath(new URL("../../target/dsh-planner.jar", import.meta.url));
var JAVA_BIN = process.env.DSH_JAVA_BIN ?? "java";
async function runPlanner(args, signal) {
  if (!existsSync(JAR_PATH)) {
    throw new Error(
      `[dsh-week-plan] \u627E\u4E0D\u5230\u5F15\u64CE jar\uFF1A${JAR_PATH}\u3002\u8BF7\u5148\u7528 \`mvn package -DskipTests\` \u6784\u5EFA\u5F15\u64CE\uFF0C\u5E76\u8BBE\u7F6E\u73AF\u5883\u53D8\u91CF DSH_PLANNER_JAR \u6307\u5411 target/dsh-planner.jar\u3002`
    );
  }
  const { stdout, stderr } = await execFileAsync(
    JAVA_BIN,
    ["-jar", JAR_PATH, ...args],
    {
      signal,
      maxBuffer: 10 * 1024 * 1024,
      // 10 MB
      timeout: 12e4,
      windowsHide: true,
      encoding: "utf8"
    }
  );
  if (stderr !== void 0 && stderr.trim() !== "") {
    for (const line of stderr.split(/\r?\n/)) {
      if (line.trim() !== "") console.error(`[dsh-week-plan] ${line.trim()}`);
    }
  }
  const trimmed = stdout.trim();
  if (!trimmed) throw new Error("Java planner produced no output");
  return JSON.parse(trimmed);
}

// src/state.ts
import { mkdir, readFile, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
async function openStateDir(agentId) {
  const key = sanitize(agentId ?? "default");
  const dir = join(tmpdir(), "dsh-week-plan", key);
  const dataDir = join(dir, "data");
  await mkdir(dataDir, { recursive: true });
  return { dir, dataDir };
}
async function writeInputs(state, inputs) {
  if (inputs.tasksText !== void 0) {
    await writeFile(join(state.dataDir, "tasks.txt"), inputs.tasksText, "utf8");
  }
  if (inputs.constraintsJson !== void 0) {
    await writeFile(join(state.dataDir, "constraints.json"), inputs.constraintsJson, "utf8");
  }
  if (inputs.suggestions !== void 0) {
    await writeFile(join(state.dir, "suggestions.json"), JSON.stringify(inputs.suggestions), "utf8");
  }
  if (inputs.decisions !== void 0) {
    await writeFile(join(state.dir, "decisions.json"), JSON.stringify(inputs.decisions), "utf8");
  }
}
async function readStateJson(state, fileName) {
  try {
    const text = await readFile(join(state.dir, fileName), "utf8");
    return JSON.parse(text);
  } catch {
    return void 0;
  }
}
function sanitize(value) {
  return value.replace(/[^A-Za-z0-9_-]/g, "_").slice(0, 128) || "default";
}

// src/index.ts
var name = "week-plan";
var inject = ["tools", "userQuestions"];
var PLANNER_INPUT_ARGS = {
  tasks_text: {
    type: "string",
    required: true,
    description: 'Task list as plain text. One task per line, format: "N. description". Colloquial Chinese is fine; the engine extracts dates, durations, and deadlines.'
  },
  constraints_json: {
    type: "string",
    required: true,
    description: 'Constraints as a JSON string. Must include: week { start, end } (ISO dates), daily_work_limit_hours (number), available_hours (object keyed by monday..sunday -> [["HH:MM","HH:MM"], ...]).'
  },
  model: {
    type: "string",
    description: 'Suggestion source. "auto" (default) follows the DSH_WEEK_PLAN_MODEL env var; "rule" uses the deterministic rule generator (no LLM calls); "mock" uses the offline deterministic mock model through the real call entry (emits [LLM CALL] logs, offline); "deepseek" calls the real DeepSeek API per task (needs DEEPSEEK_API_KEY; falls back to rule mode on failure).',
    enum: ["auto", "rule", "mock", "deepseek"]
  }
};
function modelArgs(model) {
  if (model === "mock") return ["--model", "mock"];
  if (model === "deepseek") return ["--model", "deepseek"];
  if (model === "rule") return [];
  if (process.env.DSH_WEEK_PLAN_MODEL === "deepseek" || process.env.DSH_WEEK_PLAN_MODEL === "mock") {
    return ["--model", process.env.DSH_WEEK_PLAN_MODEL];
  }
  return [];
}
var QUEUE_STATUS = {
  type: "string",
  required: true,
  enum: ["confirmed", "rejected", "undecided", "pending"]
};
var DECISION_SCHEMA = {
  type: "array",
  required: true,
  items: {
    type: "object",
    additionalProperties: false,
    properties: {
      task_id: { type: "integer", required: true },
      decision: { type: "string", required: true, enum: ["confirmed", "rejected"] }
    }
  }
};
function schedulePreview(result) {
  const lines = [];
  if (result.phase === "propose") {
    lines.push(`\u5F85\u786E\u8BA4 ${result.pending.length} \u6761\uFF0C\u5931\u8D25 ${result.failures.length} \u6761`);
    lines.push("");
    if (result.pending.length > 0) {
      lines.push("\u2500\u2500 \u5F85\u786E\u8BA4\u6392\u671F \u2500\u2500");
      for (const entry of result.pending) {
        lines.push(`  \u4EFB\u52A1${entry.task_id} | ${entry.date} ${entry.start_time}-${entry.end_time} | ${entry.priority}`);
      }
      lines.push("");
    }
    if (result.confirmation === "unavailable" && result.message) lines.push(result.message);
    return lines.join("\n");
  }
  const stats = result.stats;
  lines.push(`\u786E\u8BA4 ${stats.confirmed ?? 0} \u6761\uFF0C\u62D2\u7EDD ${stats.rejected ?? 0} \u6761\uFF0C\u672A\u51B3\u5B9A ${stats.undecided ?? 0} \u6761\uFF0C\u5931\u8D25 ${stats.failed ?? 0} \u6761`);
  lines.push("");
  if (result.schedule.length > 0) {
    lines.push("\u2500\u2500 \u6700\u7EC8\u6392\u671F\uFF08schedule_final.json\uFF09\u2500\u2500");
    for (const entry of result.schedule) {
      lines.push(`  \u4EFB\u52A1${entry.task_id} | ${entry.date} ${entry.start_time}-${entry.end_time} | ${entry.priority}`);
    }
    lines.push("");
  }
  return lines.join("\n");
}
function renderProposeResult(_args, value) {
  return [{ type: "text", text: schedulePreview(value) }];
}
function renderFinalizeResult(_args, value) {
  const result = value;
  const lines = [schedulePreview(result)];
  if (result.failures.length > 0) {
    lines.push("\u2500\u2500 \u5931\u8D25\u4EFB\u52A1\uFF08failures.json\uFF09\u2500\u2500");
    for (const failure of result.failures) {
      lines.push(`  \u4EFB\u52A1${failure.task_id} | ${failure.attribution} | attempts=${failure.attempts}`);
      lines.push(`    \u539F\u56E0\uFF1A${failure.last_error}`);
    }
    lines.push("");
  }
  lines.push(result.conservation.ok ? "\u4EFB\u52A1\u5B8C\u6574\u6027\u68C0\u67E5\u901A\u8FC7\uFF1A\u5168\u90E8\u5F85\u529E\u4E0D\u91CD\u4E0D\u6F0F\u3002" : `\u5B88\u6052\u8B66\u544A\uFF1A\u7F3A\u5931 ${result.conservation.missing.join(",") || "\u65E0"}\uFF0C\u91CD\u590D ${result.conservation.duplicated.join(",") || "\u65E0"}`);
  const llm = renderModelCallStats(result);
  if (llm.length > 0) {
    lines.push("");
    lines.push(...llm);
  }
  return [{ type: "text", text: lines.join("\n") }];
}
function renderModelCallStats(result) {
  const stats = result.stats;
  if (stats.llm_calls_by_task === void 0) return [];
  const byTask = stats.llm_calls_by_task;
  const ids = Object.keys(byTask).map(Number).sort((a, b) => a - b);
  const lines = ["\u2500\u2500 \u6A21\u578B\u8C03\u7528\u7EDF\u8BA1 \u2500\u2500"];
  lines.push(`\u603B\u6A21\u578B\u8C03\u7528\u6B21\u6570\uFF1A${stats.llm_total_calls ?? 0}`);
  lines.push(`\u672C\u6B21\u8BF7\u6C42\u8C03\u7528\uFF08request_calls\uFF09\uFF1A${stats.request_calls ?? stats.llm_total_calls ?? 0} \u6B21`);
  lines.push(`\u5168\u5C40\u7D2F\u8BA1\u8C03\u7528\uFF08cumulative_calls\uFF09\uFF1A${stats.cumulative_calls ?? 0} \u6B21`);
  for (const id of ids) lines.push(`task_id=${id} -> ${byTask[id] ?? 0} \u6B21`);
  const rerunIds = result.rerun_task_ids ?? [];
  if (rerunIds.length === 0) return lines;
  const rerunCalls = rerunIds.reduce((sum, id) => sum + (byTask[id] ?? 0), 0);
  const othersCalls = stats.others_calls ?? Math.max(0, (stats.llm_total_calls ?? 0) - rerunCalls);
  const othersUnchanged = stats.others_schedule_unchanged ?? true;
  const textChanges = new Map(
    (stats.task_text_changes ?? []).map((change) => [change.task_id, change])
  );
  lines.push("");
  lines.push("\u2500\u2500 \u589E\u91CF\u68C0\u67E5 \u2500\u2500");
  lines.push(`\u4FEE\u6539\u4EFB\u52A1\uFF1A${rerunIds.map((id) => `task_id=${id}`).join(", ")}`);
  for (const id of rerunIds) {
    const change = textChanges.get(id);
    if (change !== void 0) {
      if (change.before !== null) lines.push(`\u4FEE\u6539\u524D\u4EFB\u52A1\u5185\u5BB9\uFF1A${change.before}`);
      if (change.after !== null) lines.push(`\u4FEE\u6539\u540E\u4EFB\u52A1\u5185\u5BB9\uFF1A${change.after}`);
    }
  }
  lines.push(`\u91CD\u65B0\u8C03\u7528\u6A21\u578B\uFF1A${rerunCalls > 0 ? "\u662F" : "\u5426"}`);
  for (const id of rerunIds) lines.push(`task_id=${id} \u672C\u6B21\u65B0\u589E\u6A21\u578B\u8C03\u7528\uFF1A${byTask[id] ?? 0} \u6B21`);
  lines.push(`\u5176\u4ED6\u4EFB\u52A1\u91CD\u65B0\u8C03\u7528\u6A21\u578B\uFF1A${othersCalls > 0 ? "\u662F" : "\u5426"}`);
  lines.push(`\u5176\u4ED6\u4EFB\u52A1\u672C\u6B21\u65B0\u589E\u6A21\u578B\u8C03\u7528\uFF1A${othersCalls} \u6B21`);
  lines.push(`\u5176\u4ED6\u4EFB\u52A1\u7ED3\u679C\u4FDD\u6301\u4E0D\u53D8\uFF1A${othersUnchanged ? "\u662F" : "\u5426"}`);
  lines.push("");
  lines.push("\u2500\u2500 \u589E\u91CF\u91CD\u8DD1\u9A8C\u6536 \u2500\u2500");
  lines.push(`\u4FEE\u6539\u4EFB\u52A1\uFF1A${rerunIds.map((id) => `task_id=${id}`).join(", ")}`);
  lines.push(`\u672C\u6B21\u6A21\u578B\u8C03\u7528\uFF08request_calls\uFF09\uFF1A${stats.request_calls ?? stats.llm_total_calls ?? 0} \u6B21`);
  for (const id of rerunIds) lines.push(`task_id=${id}\uFF1A${byTask[id] ?? 0} \u6B21`);
  lines.push(`\u5176\u4ED6 ${Math.max(0, ids.length - rerunIds.length)} \u4E2A\u4EFB\u52A1\uFF1A${othersCalls} \u6B21`);
  lines.push(`\u5176\u4ED6\u4EFB\u52A1\u662F\u5426\u91CD\u65B0\u8C03\u7528\uFF1A${othersCalls > 0 ? "\u662F" : "\u5426"}`);
  lines.push(`\u5176\u4ED6\u4EFB\u52A1\u6392\u671F\u662F\u5426\u53D8\u5316\uFF1A${othersUnchanged ? "\u5426" : "\u662F"}`);
  if ((stats.llm_total_calls ?? 0) === 0) {
    lines.push("\u589E\u91CF\u9A8C\u6536\uFF1AN/A\uFF08\u89C4\u5219\u6A21\u5F0F\u65E0\u771F\u5B9E\u6A21\u578B\u8C03\u7528\uFF09");
  } else if (rerunCalls > 0 && othersCalls === 0 && othersUnchanged) {
    lines.push("\u589E\u91CF\u9A8C\u6536\uFF1APASS");
  } else {
    lines.push(`\u589E\u91CF\u9A8C\u6536\uFF1AFAIL\uFF08\u91CD\u8DD1\u4EFB\u52A1\u8C03\u7528=${rerunCalls}\uFF0C\u5176\u4ED6\u4EFB\u52A1\u8C03\u7528=${othersCalls}\uFF0C\u5176\u4ED6\u4EFB\u52A1\u6392\u671F\u4E0D\u53D8=${othersUnchanged}\uFF09`);
  }
  return lines;
}
function renderValidateResult(_args, value) {
  const result = value;
  const lines = [];
  if (result.ok) {
    lines.push(`\u6821\u9A8C\u901A\u8FC7\uFF1A${result.stats.total} \u6761\u5EFA\u8BAE\u5168\u90E8\u5408\u6CD5\uFF0C\u53EF\u63D0\u4EA4 week_plan_commit\u3002`);
    return [{ type: "text", text: lines.join("\n") }];
  }
  lines.push(`\u6821\u9A8C\u672A\u901A\u8FC7\uFF1A${result.errors.length} \u6761\u6709\u8BEF\uFF0C${result.global_errors.length} \u4E2A\u5168\u5C40\u95EE\u9898\u3002\u4FEE\u6B63\u5EFA\u8BAE\u540E\u91CD\u65B0\u8C03\u7528\u672C\u5DE5\u5177\uFF08\u6700\u591A\u91CD\u8BD5 3 \u6B21\uFF09\u3002`);
  lines.push("");
  for (const error of result.errors) {
    lines.push(`\u4EFB\u52A1 ${error.task_id}\uFF08${error.attribution}\uFF09`);
    for (const message of error.messages) lines.push(`  - ${message}`);
  }
  for (const message of result.global_errors) lines.push(`- ${message}`);
  return [{ type: "text", text: lines.join("\n") }];
}
function confirmQuestions(pending) {
  return pending.map((entry) => ({
    id: `task-${entry.task_id}`,
    header: "week-plan-confirm",
    question: `\u4EFB\u52A1 ${entry.task_id}\uFF1A${entry.date} ${entry.start_time}-${entry.end_time}\uFF08${entry.priority}\uFF09`,
    detail: `### \u4EFB\u52A1 ${entry.task_id}
${entry.reason}

\u5EFA\u8BAE\u65F6\u95F4\uFF1A**${entry.date} ${entry.start_time}\u2013${entry.end_time}**\uFF08\u4F18\u5148\u7EA7 ${entry.priority}\uFF09`,
    options: [{ label: "\u786E\u8BA4" }, { label: "\u62D2\u7EDD" }]
  }));
}
function answersToDecisions(answers, now) {
  const decisions = [];
  for (const answer of answers) {
    const match = /^task-(\d+)$/.exec(answer.id);
    if (match === null) continue;
    decisions.push({
      task_id: Number(match[1]),
      decision: answer.selected.includes("\u786E\u8BA4") ? "confirmed" : "rejected",
      decided_at: now
    });
  }
  return decisions;
}
function queueWithStatus(pending, decisions) {
  const decisionByTask = new Map(decisions.map((decision) => [decision.task_id, decision.decision]));
  return pending.map((entry) => ({
    ...entry,
    status: decisionByTask.get(entry.task_id) ?? "undecided"
  }));
}
function taskNamesOf(tasksText) {
  const names = /* @__PURE__ */ new Map();
  for (const line of tasksText.split(/\r?\n/)) {
    const match = /^(\d+)\.\s*(.+)$/.exec(line.trim());
    if (match !== null) names.set(Number(match[1]), match[2]);
  }
  return names;
}
function withTaskNames(entries, tasksText) {
  const names = taskNamesOf(tasksText);
  return entries.map((entry) => ({
    ...entry,
    ...names.has(entry.task_id) ? { task_name: names.get(entry.task_id).slice(0, 24) } : {}
  }));
}
async function propose(state, model, signal) {
  const args = [
    "--mode",
    "propose",
    "--input-dir",
    state.dataDir,
    "--output-dir",
    state.dir,
    "--json-stdout",
    "--quiet",
    ...modelArgs(model)
  ];
  const raw = await runPlanner(args, signal);
  return { ...raw, state_dir: state.dir };
}
async function finalize(state, signal) {
  const raw = await runPlanner(
    ["--mode", "finalize", "--input-dir", state.dataDir, "--output-dir", state.dir, "--json-stdout", "--quiet"],
    signal
  );
  return { ...raw, state_dir: state.dir };
}
function apply(ctx) {
  ctx.tools.register(defineTool({
    name: "week_plan_propose",
    description: 'Run the weekly planning engine over a task list and constraints and return the PENDING queue: every task that passed schema / available-hours / business-rule validation, plus the failures (with attribution model_error / input_problem / rule_too_strict). Nothing is written to the final table yet. Show the queue to the user; then call week_plan_generate to confirm, or week_plan_replan to re-run changed tasks only. Pass model: "mock" (offline deterministic, emits real [LLM CALL] logs), "deepseek" (real API, needs DEEPSEEK_API_KEY), "rule", or "auto".',
    parameters: { ...PLANNER_INPUT_ARGS },
    output: {
      schema: {
        type: "object",
        additionalProperties: true,
        properties: {
          phase: { type: "string", required: true },
          pending: { type: "array", required: true },
          failures: { type: "array", required: true },
          stats: { type: "object", required: true, additionalProperties: true },
          state_dir: { type: "string", required: true }
        }
      },
      render: renderProposeResult,
      presentationMeta: (_args, value) => value
    },
    presentCall: () => ({ card: "generic", title: "\u5468\u8BA1\u5212 \xB7 \u5F85\u786E\u8BA4\u961F\u5217", kind: "other" }),
    async execute(args, exec) {
      const state = await openStateDir(exec.agent === void 0 ? void 0 : String(exec.agent.id));
      await writeInputs(state, { tasksText: args.tasks_text, constraintsJson: args.constraints_json });
      const raw = await propose(state, args.model, exec.signal);
      return {
        ...raw,
        pending: withTaskNames(raw.pending, args.tasks_text)
      };
    }
  }));
  ctx.tools.register(defineTool({
    name: "week_plan_generate",
    description: 'Full two-phase weekly planning: propose a pending queue, ask the user to confirm or reject EACH entry in the UI (per-task questions; the tool pauses until the human answers), then write schedule_final.json with only the confirmed entries and failures.json with the engine failures. Rejected entries stay out of the final table. Prefer week_plan_replan when only some tasks changed. Pass model: "mock" | "deepseek" | "rule" | "auto".',
    parameters: { ...PLANNER_INPUT_ARGS },
    output: {
      schema: {
        type: "object",
        additionalProperties: true,
        properties: {
          phase: { type: "string", required: true },
          schedule: { type: "array" },
          decisions: { type: "array" },
          undecided: { type: "array" },
          failures: { type: "array", required: true },
          stats: { type: "object", required: true, additionalProperties: true },
          conservation: { type: "object", additionalProperties: true },
          queue: { type: "array", items: {
            type: "object",
            additionalProperties: true,
            properties: {
              task_id: { type: "integer", required: true },
              date: { type: "string", required: true },
              start_time: { type: "string", required: true },
              end_time: { type: "string", required: true },
              priority: { type: "string", required: true },
              reason: { type: "string", required: true },
              status: QUEUE_STATUS
            }
          } },
          state_dir: { type: "string", required: true }
        }
      },
      render: renderFinalizeResult,
      presentationMeta: (_args, value) => value
    },
    presentCall: () => ({ card: "generic", title: "\u5468\u8BA1\u5212 \xB7 \u751F\u6210\u5E76\u786E\u8BA4", kind: "other" }),
    async execute(args, exec) {
      const state = await openStateDir(exec.agent === void 0 ? void 0 : String(exec.agent.id));
      await writeInputs(state, { tasksText: args.tasks_text, constraintsJson: args.constraints_json });
      const proposed = await propose(state, args.model, exec.signal);
      if (proposed.pending.length === 0) {
        const result = await finalize(state, exec.signal);
        return { ...result, queue: [] };
      }
      try {
        const asked = await ctx.userQuestions.ask({
          questions: confirmQuestions(proposed.pending),
          ...exec.agent !== void 0 ? { agent: exec.agent } : {},
          signal: exec.signal
        });
        const now = (/* @__PURE__ */ new Date()).toISOString();
        const decisions = answersToDecisions(asked.answers, now);
        await writeInputs(state, { decisions });
        const result = await finalize(state, exec.signal);
        return {
          ...result,
          stats: {
            ...result.stats,
            ...proposed.stats,
            rerun_count: 0
          },
          queue: withTaskNames(queueWithStatus(proposed.pending, decisions), args.tasks_text)
        };
      } catch (error) {
        const message = error instanceof Error ? error.message : String(error);
        return {
          ...proposed,
          rerun_task_ids: [],
          confirmation: "unavailable",
          message: `\u672A\u80FD\u8FDB\u5165\u754C\u9762\u786E\u8BA4\uFF08${message}\uFF09\u3002\u5F85\u786E\u8BA4\u961F\u5217\u5DF2\u751F\u6210\u4F46\u672A\u5199\u5165\u7EC8\u8868\uFF1B\u8BF7\u5728 DSH Web \u754C\u9762\u4E2D\u91CD\u8BD5\uFF0C\u6216\u8BA9\u7528\u6237\u9010\u6761\u786E\u8BA4\u540E\u8C03\u7528 week_plan_generate\u3002`
        };
      }
    }
  }));
  ctx.tools.register(defineTool({
    name: "week_plan_replan",
    description: 'Incremental re-planning: after the user edits ONE task in the task list, call this tool to re-run only the changed tasks (detected by comparing the previous tasks snapshot, or given explicitly via only_task_ids). Already-confirmed entries stay locked and occupy their time slots. The user confirms/rejects the re-run entries in the UI; everything else keeps its previous decision. Pass model: "mock" | "deepseek" | "rule" | "auto".',
    parameters: {
      ...PLANNER_INPUT_ARGS,
      only_task_ids: {
        type: "array",
        description: "Optional explicit task ids to re-run (e.g. [6]). Without it, changed tasks are detected automatically.",
        items: { type: "integer" }
      }
    },
    output: {
      schema: {
        type: "object",
        additionalProperties: true,
        properties: {
          phase: { type: "string", required: true },
          schedule: { type: "array" },
          decisions: { type: "array" },
          undecided: { type: "array" },
          failures: { type: "array", required: true },
          stats: { type: "object", required: true, additionalProperties: true },
          conservation: { type: "object", additionalProperties: true },
          queue: { type: "array", items: {
            type: "object",
            additionalProperties: true,
            properties: {
              task_id: { type: "integer", required: true },
              date: { type: "string", required: true },
              start_time: { type: "string", required: true },
              end_time: { type: "string", required: true },
              priority: { type: "string", required: true },
              reason: { type: "string", required: true },
              status: QUEUE_STATUS
            }
          } },
          rerun_task_ids: { type: "array", items: { type: "integer" } },
          state_dir: { type: "string", required: true }
        }
      },
      render: renderFinalizeResult,
      presentationMeta: (_args, value) => value
    },
    presentCall: () => ({ card: "generic", title: "\u5468\u8BA1\u5212 \xB7 \u589E\u91CF\u91CD\u6392", kind: "other" }),
    async execute(args, exec) {
      const state = await openStateDir(exec.agent === void 0 ? void 0 : String(exec.agent.id));
      await writeInputs(state, { tasksText: args.tasks_text, constraintsJson: args.constraints_json });
      const jarArgs = [
        "--mode",
        "propose",
        "--incremental",
        "--input-dir",
        state.dataDir,
        "--output-dir",
        state.dir,
        "--json-stdout",
        "--quiet",
        ...modelArgs(args.model)
      ];
      if (args.only_task_ids !== void 0 && args.only_task_ids.length > 0) {
        jarArgs.push("--only-task-ids", args.only_task_ids.join(","));
      }
      const raw = await runPlanner(jarArgs, exec.signal);
      const proposed = { ...raw, state_dir: state.dir };
      const rerunIds = Array.isArray(proposed.stats?.rerun_task_ids) ? proposed.stats.rerun_task_ids : [];
      const previousDecisions = await readStateJson(state, "decisions.json") ?? [];
      const previousByTask = new Map(previousDecisions.map((decision) => [decision.task_id, decision]));
      const rerunSet = new Set(rerunIds);
      const kept = previousDecisions.filter((decision) => !rerunSet.has(decision.task_id));
      const rerunPending = proposed.pending.filter((entry) => rerunSet.has(entry.task_id));
      let merged = kept;
      if (rerunPending.length > 0) {
        try {
          const asked = await ctx.userQuestions.ask({
            questions: confirmQuestions(rerunPending),
            ...exec.agent !== void 0 ? { agent: exec.agent } : {},
            signal: exec.signal
          });
          const now = (/* @__PURE__ */ new Date()).toISOString();
          merged = [...kept, ...answersToDecisions(asked.answers, now)];
          await writeInputs(state, { decisions: merged });
        } catch (error) {
          const message = error instanceof Error ? error.message : String(error);
          return {
            ...proposed,
            rerun_task_ids: rerunIds,
            confirmation: "unavailable",
            message: `\u672A\u80FD\u8FDB\u5165\u754C\u9762\u786E\u8BA4\uFF08${message}\uFF09\u3002\u91CD\u6392\u7ED3\u679C\u5DF2\u751F\u6210\u4F46\u672A\u5199\u5165\u7EC8\u8868\u3002`
          };
        }
      } else {
        await writeInputs(state, { decisions: merged });
      }
      const result = await finalize(state, exec.signal);
      return {
        ...result,
        stats: {
          ...result.stats,
          ...proposed.stats,
          rerun_count: rerunIds.length
        },
        queue: withTaskNames(queueWithStatus(proposed.pending, merged), args.tasks_text),
        rerun_task_ids: rerunIds
      };
    }
  }));
  ctx.tools.register(defineTool({
    name: "week_plan_validate",
    description: "Validate model-generated schedule suggestions against the three rule layers (schema, available_hours, business rules) plus overlap and daily-limit checks. Returns per-task errors with attribution (model_error / input_problem / rule_too_strict) and global errors. The model should fix the suggestions based on the errors and re-validate, up to 3 attempts, then call week_plan_commit.",
    parameters: {
      ...PLANNER_INPUT_ARGS,
      suggestions: {
        type: "array",
        required: true,
        description: "Model-generated schedule suggestions. One object per task.",
        items: {
          type: "object",
          additionalProperties: false,
          properties: {
            task_id: { type: "integer", required: true },
            date: { type: "string", required: true },
            start_time: { type: "string", required: true },
            end_time: { type: "string", required: true },
            priority: { type: "string", required: true, enum: ["\u9AD8", "\u4E2D", "\u4F4E"] },
            reason: { type: "string", required: true }
          }
        }
      }
    },
    output: {
      schema: {
        type: "object",
        additionalProperties: true,
        properties: {
          phase: { type: "string", required: true },
          ok: { type: "boolean", required: true },
          errors: { type: "array", required: true },
          global_errors: { type: "array", required: true },
          stats: { type: "object", required: true, additionalProperties: true },
          state_dir: { type: "string", required: true }
        }
      },
      render: renderValidateResult,
      presentationMeta: (_args, value) => value
    },
    presentCall: () => ({ card: "generic", title: "\u5468\u8BA1\u5212 \xB7 \u6821\u9A8C\u5EFA\u8BAE", kind: "other" }),
    async execute(args, exec) {
      const state = await openStateDir(exec.agent === void 0 ? void 0 : String(exec.agent.id));
      await writeInputs(state, {
        tasksText: args.tasks_text,
        constraintsJson: args.constraints_json,
        suggestions: args.suggestions
      });
      const raw = await runPlanner(
        [
          "--mode",
          "validate",
          "--input-dir",
          state.dataDir,
          "--output-dir",
          state.dir,
          "--suggestions-file",
          `${state.dir}/suggestions.json`,
          "--json-stdout",
          "--quiet"
        ],
        exec.signal
      );
      return { ...raw, state_dir: state.dir };
    }
  }));
  ctx.tools.register(defineTool({
    name: "week_plan_commit",
    description: "Commit the final model-generated suggestions: re-validates every suggestion (the engine never trusts the caller), writes only the user-CONFIRMED entries into schedule_final.json, records rejected decisions, and reports every invalid or missing suggestion in failures.json with attribution. The decisions must come from the user \u2014 ask with ask_user_question before calling this tool.",
    parameters: {
      ...PLANNER_INPUT_ARGS,
      suggestions: {
        type: "array",
        required: true,
        description: "Final model-generated suggestions (already validated with week_plan_validate).",
        items: {
          type: "object",
          additionalProperties: false,
          properties: {
            task_id: { type: "integer", required: true },
            date: { type: "string", required: true },
            start_time: { type: "string", required: true },
            end_time: { type: "string", required: true },
            priority: { type: "string", required: true, enum: ["\u9AD8", "\u4E2D", "\u4F4E"] },
            reason: { type: "string", required: true }
          }
        }
      },
      decisions: DECISION_SCHEMA
    },
    output: {
      schema: {
        type: "object",
        additionalProperties: true,
        properties: {
          phase: { type: "string", required: true },
          schedule: { type: "array", required: true },
          decisions: { type: "array", required: true },
          undecided: { type: "array", required: true },
          failures: { type: "array", required: true },
          stats: { type: "object", required: true, additionalProperties: true },
          conservation: { type: "object", required: true, additionalProperties: true },
          state_dir: { type: "string", required: true }
        }
      },
      render: renderFinalizeResult,
      presentationMeta: (_args, value) => value
    },
    presentCall: () => ({ card: "generic", title: "\u5468\u8BA1\u5212 \xB7 \u63D0\u4EA4\u7EC8\u8868", kind: "other" }),
    async execute(args, exec) {
      const state = await openStateDir(exec.agent === void 0 ? void 0 : String(exec.agent.id));
      await writeInputs(state, {
        tasksText: args.tasks_text,
        constraintsJson: args.constraints_json,
        suggestions: args.suggestions,
        decisions: args.decisions
      });
      const raw = await runPlanner(
        [
          "--mode",
          "commit",
          "--input-dir",
          state.dataDir,
          "--output-dir",
          state.dir,
          "--suggestions-file",
          `${state.dir}/suggestions.json`,
          "--decisions-file",
          `${state.dir}/decisions.json`,
          "--json-stdout",
          "--quiet"
        ],
        exec.signal
      );
      return { ...raw, state_dir: state.dir };
    }
  }));
}
export {
  apply,
  inject,
  name
};
