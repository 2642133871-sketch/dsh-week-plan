/**
 * DSH Host Plugin: Week Plan (DSH 周计划助手).
 *
 * Bridges the Java planner engine as model-facing tools:
 *
 * - week_plan_propose  引擎两阶段之一：生成待确认队列（不写终表）
 * - week_plan_generate 引擎两阶段全流程：propose → 界面逐条确认 → finalize
 * - week_plan_replan   增量重排：改一条原文只重跑该条，其余锁定
 * - week_plan_validate 校验模型建议，错误回灌模型（模型最多重试 3 次）
 * - week_plan_commit   模型建议提交：最终校验 + 按决定写入终表
 *
 * Confirmation goes through ctx.userQuestions.ask: the DSH web UI renders
 * the pending queue as per-task 确认/拒绝 questions; nothing enters
 * schedule_final.json without a user decision (no --auto-confirm).
 *
 * @module dsh-week-plan
 */

import type { Context } from '@deepseek-ai/cordis'
import { defineTool } from '@deepseek-ai/dsh-tools'
import '@deepseek-ai/dsh-user-questions'
import type { AskUserQuestionItem } from '@deepseek-ai/dsh-user-questions'
import type { ContentBlock } from '@deepseek-ai/dsh-llm'
import { runPlanner } from './jar.ts'
import { openStateDir, readStateJson, writeInputs } from './state.ts'
import type { StateDir } from './state.ts'
import type {
  DecisionEntry, FinalizeResult, ProposeResult, QueueEntry, ScheduleEntry, ValidateResult,
} from './types.ts'

export const name = 'week-plan'
export const inject = ['tools', 'userQuestions']

const PLANNER_INPUT_ARGS = {
  tasks_text: {
    type: 'string',
    required: true,
    description:
      'Task list as plain text. One task per line, format: "N. description". '
      + 'Colloquial Chinese is fine; the engine extracts dates, durations, and deadlines.',
  },
  constraints_json: {
    type: 'string',
    required: true,
    description:
      'Constraints as a JSON string. Must include: week { start, end } (ISO dates), '
      + 'daily_work_limit_hours (number), available_hours (object keyed by monday..sunday '
      + '-> [["HH:MM","HH:MM"], ...]).',
  },
  model: {
    type: 'string',
    description:
      'Suggestion source. "auto" (default) follows the DSH_WEEK_PLAN_MODEL env var; '
      + '"rule" uses the deterministic rule generator (no LLM calls); '
      + '"mock" uses the offline deterministic mock model through the real call entry '
      + '(emits [LLM CALL] logs, offline); "deepseek" calls the real DeepSeek API per task '
      + '(needs DEEPSEEK_API_KEY; falls back to rule mode on failure).',
    enum: ['auto', 'rule', 'mock', 'deepseek'],
  },
} as const

/** Resolve the model argument into engine --model flags. */
function modelArgs(model: unknown): string[] {
  if (model === 'mock') return ['--model', 'mock']
  if (model === 'deepseek') return ['--model', 'deepseek']
  if (model === 'rule') return []
  // auto: follow the process environment (backward compatible)
  if (process.env.DSH_WEEK_PLAN_MODEL === 'deepseek' || process.env.DSH_WEEK_PLAN_MODEL === 'mock') {
    return ['--model', process.env.DSH_WEEK_PLAN_MODEL]
  }
  return []
}

const QUEUE_STATUS = {
  type: 'string',
  required: true,
  enum: ['confirmed', 'rejected', 'undecided', 'pending'],
} as const

const DECISION_SCHEMA = {
  type: 'array',
  required: true,
  items: {
    type: 'object',
    additionalProperties: false,
    properties: {
      task_id: { type: 'integer', required: true },
      decision: { type: 'string', required: true, enum: ['confirmed', 'rejected'] },
    },
  },
} as const

// ── presentation ─────────────────────────────────────────────

function schedulePreview(result: FinalizeResult | ProposeResult): string {
  const lines: string[] = []
  if (result.phase === 'propose') {
    lines.push(`待确认 ${result.pending.length} 条，失败 ${result.failures.length} 条`)
    lines.push('')
    if (result.pending.length > 0) {
      lines.push('── 待确认排期 ──')
      for (const entry of result.pending) {
        lines.push(`  任务${entry.task_id} | ${entry.date} ${entry.start_time}-${entry.end_time} | ${entry.priority}`)
      }
      lines.push('')
    }
    if (result.confirmation === 'unavailable' && result.message) lines.push(result.message)
    return lines.join('\n')
  }
  const stats = result.stats
  lines.push(`确认 ${stats.confirmed ?? 0} 条，拒绝 ${stats.rejected ?? 0} 条，未决定 ${stats.undecided ?? 0} 条，失败 ${stats.failed ?? 0} 条`)
  lines.push('')
  if (result.schedule.length > 0) {
    lines.push('── 最终排期（schedule_final.json）──')
    for (const entry of result.schedule) {
      lines.push(`  任务${entry.task_id} | ${entry.date} ${entry.start_time}-${entry.end_time} | ${entry.priority}`)
    }
    lines.push('')
  }
  return lines.join('\n')
}

function renderProposeResult(_args: unknown, value: unknown): ContentBlock[] {
  return [{ type: 'text', text: schedulePreview(value as ProposeResult) }]
}

function renderFinalizeResult(_args: unknown, value: unknown): ContentBlock[] {
  const result = value as FinalizeResult
  const lines: string[] = [schedulePreview(result)]
  if (result.failures.length > 0) {
    lines.push('── 失败任务（failures.json）──')
    for (const failure of result.failures) {
      lines.push(`  任务${failure.task_id} | ${failure.attribution} | attempts=${failure.attempts}`)
      lines.push(`    原因：${failure.last_error}`)
    }
    lines.push('')
  }
  lines.push(result.conservation.ok
    ? '任务完整性检查通过：全部待办不重不漏。'
    : `守恒警告：缺失 ${result.conservation.missing.join(',') || '无'}，重复 ${result.conservation.duplicated.join(',') || '无'}`)
  const llm = renderModelCallStats(result)
  if (llm.length > 0) {
    lines.push('')
    lines.push(...llm)
  }
  return [{ type: 'text', text: lines.join('\n') }]
}

/** 模型调用统计 / 增量检查 / 增量重跑验收块（仅当引擎返回 llm_calls_by_task 时展示）。 */
function renderModelCallStats(result: FinalizeResult): string[] {
  const stats = result.stats
  if (stats.llm_calls_by_task === undefined) return []
  const byTask = stats.llm_calls_by_task
  const ids = Object.keys(byTask).map(Number).sort((a, b) => a - b)
  const lines: string[] = ['── 模型调用统计 ──']
  lines.push(`总模型调用次数：${stats.llm_total_calls ?? 0}`)
  lines.push(`本次请求调用（request_calls）：${stats.request_calls ?? stats.llm_total_calls ?? 0} 次`)
  lines.push(`全局累计调用（cumulative_calls）：${stats.cumulative_calls ?? 0} 次`)
  for (const id of ids) lines.push(`task_id=${id} -> ${byTask[id] ?? 0} 次`)

  const rerunIds = result.rerun_task_ids ?? []
  if (rerunIds.length === 0) return lines

  const rerunCalls = rerunIds.reduce((sum, id) => sum + (byTask[id] ?? 0), 0)
  const othersCalls = stats.others_calls ?? Math.max(0, (stats.llm_total_calls ?? 0) - rerunCalls)
  const othersUnchanged = stats.others_schedule_unchanged ?? true
  const textChanges = new Map(
    (stats.task_text_changes ?? []).map(change => [change.task_id, change]),
  )

  lines.push('')
  lines.push('── 增量检查 ──')
  lines.push(`修改任务：${rerunIds.map(id => `task_id=${id}`).join(', ')}`)
  for (const id of rerunIds) {
    const change = textChanges.get(id)
    if (change !== undefined) {
      if (change.before !== null) lines.push(`修改前任务内容：${change.before}`)
      if (change.after !== null) lines.push(`修改后任务内容：${change.after}`)
    }
  }
  lines.push(`重新调用模型：${rerunCalls > 0 ? '是' : '否'}`)
  for (const id of rerunIds) lines.push(`task_id=${id} 本次新增模型调用：${byTask[id] ?? 0} 次`)
  lines.push(`其他任务重新调用模型：${othersCalls > 0 ? '是' : '否'}`)
  lines.push(`其他任务本次新增模型调用：${othersCalls} 次`)
  lines.push(`其他任务结果保持不变：${othersUnchanged ? '是' : '否'}`)

  lines.push('')
  lines.push('── 增量重跑验收 ──')
  lines.push(`修改任务：${rerunIds.map(id => `task_id=${id}`).join(', ')}`)
  lines.push(`本次模型调用（request_calls）：${stats.request_calls ?? stats.llm_total_calls ?? 0} 次`)
  for (const id of rerunIds) lines.push(`task_id=${id}：${byTask[id] ?? 0} 次`)
  lines.push(`其他 ${Math.max(0, ids.length - rerunIds.length)} 个任务：${othersCalls} 次`)
  lines.push(`其他任务是否重新调用：${othersCalls > 0 ? '是' : '否'}`)
  lines.push(`其他任务排期是否变化：${othersUnchanged ? '否' : '是'}`)
  if ((stats.llm_total_calls ?? 0) === 0) {
    lines.push('增量验收：N/A（规则模式无真实模型调用）')
  } else if (rerunCalls > 0 && othersCalls === 0 && othersUnchanged) {
    lines.push('增量验收：PASS')
  } else {
    lines.push(`增量验收：FAIL（重跑任务调用=${rerunCalls}，其他任务调用=${othersCalls}，其他任务排期不变=${othersUnchanged}）`)
  }
  return lines
}

function renderValidateResult(_args: unknown, value: unknown): ContentBlock[] {
  const result = value as ValidateResult
  const lines: string[] = []
  if (result.ok) {
    lines.push(`校验通过：${result.stats.total} 条建议全部合法，可提交 week_plan_commit。`)
    return [{ type: 'text', text: lines.join('\n') }]
  }
  lines.push(`校验未通过：${result.errors.length} 条有误，${result.global_errors.length} 个全局问题。修正建议后重新调用本工具（最多重试 3 次）。`)
  lines.push('')
  for (const error of result.errors) {
    lines.push(`任务 ${error.task_id}（${error.attribution}）`)
    for (const message of error.messages) lines.push(`  - ${message}`)
  }
  for (const message of result.global_errors) lines.push(`- ${message}`)
  return [{ type: 'text', text: lines.join('\n') }]
}

// ── confirmation via userQuestions ───────────────────────────

function confirmQuestions(pending: ScheduleEntry[]): AskUserQuestionItem[] {
  return pending.map(entry => ({
    id: `task-${entry.task_id}`,
    header: 'week-plan-confirm',
    question: `任务 ${entry.task_id}：${entry.date} ${entry.start_time}-${entry.end_time}（${entry.priority}）`,
    detail: `### 任务 ${entry.task_id}\n${entry.reason}\n\n建议时间：**${entry.date} ${entry.start_time}–${entry.end_time}**（优先级 ${entry.priority}）`,
    options: [{ label: '确认' }, { label: '拒绝' }],
  }))
}

function answersToDecisions(
  answers: Array<{ id: string; selected: string[]; custom?: string }>,
  now: string,
): DecisionEntry[] {
  const decisions: DecisionEntry[] = []
  for (const answer of answers) {
    const match = /^task-(\d+)$/.exec(answer.id)
    if (match === null) continue
    decisions.push({
      task_id: Number(match[1]),
      decision: answer.selected.includes('确认') ? 'confirmed' : 'rejected',
      decided_at: now,
    })
  }
  return decisions
}

function queueWithStatus(
  pending: ScheduleEntry[],
  decisions: DecisionEntry[],
): QueueEntry[] {
  const decisionByTask = new Map(decisions.map(decision => [decision.task_id, decision.decision]))
  return pending.map(entry => ({
    ...entry,
    status: decisionByTask.get(entry.task_id) ?? 'undecided',
  }))
}

/** 从 tasks_text 解析 任务编号 → 原文名称（界面展示用户输入的任务名）。 */
function taskNamesOf(tasksText: string): Map<number, string> {
  const names = new Map<number, string>()
  for (const line of tasksText.split(/\r?\n/)) {
    const match = /^(\d+)\.\s*(.+)$/.exec(line.trim())
    if (match !== null) names.set(Number(match[1]), match[2])
  }
  return names
}

/** 给条目注入 task_name（来自用户原文，最长 24 字）。 */
function withTaskNames<T extends { task_id: number }>(entries: T[], tasksText: string): (T & { task_name?: string })[] {
  const names = taskNamesOf(tasksText)
  return entries.map(entry => ({
    ...entry,
    ...(names.has(entry.task_id)
      ? { task_name: names.get(entry.task_id)!.slice(0, 24) }
      : {}),
  }))
}

// ── shared runners ───────────────────────────────────────────

async function propose(state: StateDir, model: unknown, signal?: AbortSignal): Promise<ProposeResult> {
  const args = [
    '--mode', 'propose',
    '--input-dir', state.dataDir, '--output-dir', state.dir,
    '--json-stdout', '--quiet',
    ...modelArgs(model),
  ]
  const raw = await runPlanner(args, signal)
  return { ...raw, state_dir: state.dir } as unknown as ProposeResult
}

async function finalize(state: StateDir, signal?: AbortSignal): Promise<FinalizeResult> {
  const raw = await runPlanner(
    ['--mode', 'finalize', '--input-dir', state.dataDir, '--output-dir', state.dir, '--json-stdout', '--quiet'],
    signal,
  )
  return { ...raw, state_dir: state.dir } as unknown as FinalizeResult
}

// ── plugin body ──────────────────────────────────────────────

export function apply(ctx: Context): void {
  ctx.tools.register(defineTool({
    name: 'week_plan_propose',
    description:
      'Run the weekly planning engine over a task list and constraints and return the PENDING queue: '
      + 'every task that passed schema / available-hours / business-rule validation, plus the failures '
      + '(with attribution model_error / input_problem / rule_too_strict). Nothing is written to the final '
      + 'table yet. Show the queue to the user; then call week_plan_generate to confirm, or week_plan_replan '
      + 'to re-run changed tasks only. Pass model: "mock" (offline deterministic, emits real [LLM CALL] logs), '
      + '"deepseek" (real API, needs DEEPSEEK_API_KEY), "rule", or "auto".',
    parameters: { ...PLANNER_INPUT_ARGS },
    output: {
      schema: {
        type: 'object',
        additionalProperties: true,
        properties: {
          phase: { type: 'string', required: true },
          pending: { type: 'array', required: true },
          failures: { type: 'array', required: true },
          stats: { type: 'object', required: true, additionalProperties: true },
          state_dir: { type: 'string', required: true },
        },
      },
      render: renderProposeResult,
      presentationMeta: (_args, value) => value,
    },
    presentCall: () => ({ card: 'generic', title: '周计划 · 待确认队列', kind: 'other' }),
    async execute(args, exec) {
      const state = await openStateDir(exec.agent === undefined ? undefined : String(exec.agent.id))
      await writeInputs(state, { tasksText: args.tasks_text, constraintsJson: args.constraints_json })
      const raw = await propose(state, args.model, exec.signal)
      return {
        ...raw,
        pending: withTaskNames(raw.pending as ScheduleEntry[], args.tasks_text),
      } as unknown as ProposeResult
    },
  }))

  ctx.tools.register(defineTool({
    name: 'week_plan_generate',
    description:
      'Full two-phase weekly planning: propose a pending queue, ask the user to confirm or reject EACH entry '
      + 'in the UI (per-task questions; the tool pauses until the human answers), then write schedule_final.json '
      + 'with only the confirmed entries and failures.json with the engine failures. '
      + 'Rejected entries stay out of the final table. Prefer week_plan_replan when only some tasks changed. '
      + 'Pass model: "mock" | "deepseek" | "rule" | "auto".',
    parameters: { ...PLANNER_INPUT_ARGS },
    output: {
      schema: {
        type: 'object',
        additionalProperties: true,
        properties: {
          phase: { type: 'string', required: true },
          schedule: { type: 'array' },
          decisions: { type: 'array' },
          undecided: { type: 'array' },
          failures: { type: 'array', required: true },
          stats: { type: 'object', required: true, additionalProperties: true },
          conservation: { type: 'object', additionalProperties: true },
          queue: { type: 'array', items: {
            type: 'object',
            additionalProperties: true,
            properties: {
              task_id: { type: 'integer', required: true },
              date: { type: 'string', required: true },
              start_time: { type: 'string', required: true },
              end_time: { type: 'string', required: true },
              priority: { type: 'string', required: true },
              reason: { type: 'string', required: true },
              status: QUEUE_STATUS,
            },
          } },
          state_dir: { type: 'string', required: true },
        },
      },
      render: renderFinalizeResult,
      presentationMeta: (_args, value) => value,
    },
    presentCall: () => ({ card: 'generic', title: '周计划 · 生成并确认', kind: 'other' }),
    async execute(args, exec) {
      const state = await openStateDir(exec.agent === undefined ? undefined : String(exec.agent.id))
      await writeInputs(state, { tasksText: args.tasks_text, constraintsJson: args.constraints_json })
      const proposed = await propose(state, args.model, exec.signal)

      // Everything failed: nothing to confirm; write the final state anyway.
      if (proposed.pending.length === 0) {
        const result = await finalize(state, exec.signal)
        return { ...result, queue: [] }
      }

      try {
        const asked = await ctx.userQuestions.ask({
          questions: confirmQuestions(proposed.pending),
          ...exec.agent !== undefined ? { agent: exec.agent } : {},
          signal: exec.signal,
        })
        const now = new Date().toISOString()
        const decisions = answersToDecisions(asked.answers, now)
        await writeInputs(state, { decisions })
        const result = await finalize(state, exec.signal)
        return {
          ...result,
          stats: {
            ...result.stats,
            ...proposed.stats,
            rerun_count: 0,
          },
          queue: withTaskNames(queueWithStatus(proposed.pending, decisions), args.tasks_text),
        }
      } catch (error) {
        // Headless runtime, aborted, or no UI provider: keep the queue, write nothing final.
        const message = error instanceof Error ? error.message : String(error)
        return {
          ...proposed,
          rerun_task_ids: [],
          confirmation: 'unavailable',
          message: `未能进入界面确认（${message}）。待确认队列已生成但未写入终表；请在 DSH Web 界面中重试，或让用户逐条确认后调用 week_plan_generate。`,
        }
      }
    },
  }))

  ctx.tools.register(defineTool({
    name: 'week_plan_replan',
    description:
      'Incremental re-planning: after the user edits ONE task in the task list, call this tool to re-run '
      + 'only the changed tasks (detected by comparing the previous tasks snapshot, or given explicitly via '
      + 'only_task_ids). Already-confirmed entries stay locked and occupy their time slots. '
      + 'The user confirms/rejects the re-run entries in the UI; everything else keeps its previous decision. '
      + 'Pass model: "mock" | "deepseek" | "rule" | "auto".',
    parameters: {
      ...PLANNER_INPUT_ARGS,
      only_task_ids: {
        type: 'array',
        description: 'Optional explicit task ids to re-run (e.g. [6]). Without it, changed tasks are detected automatically.',
        items: { type: 'integer' },
      },
    },
    output: {
      schema: {
        type: 'object',
        additionalProperties: true,
        properties: {
          phase: { type: 'string', required: true },
          schedule: { type: 'array' },
          decisions: { type: 'array' },
          undecided: { type: 'array' },
          failures: { type: 'array', required: true },
          stats: { type: 'object', required: true, additionalProperties: true },
          conservation: { type: 'object', additionalProperties: true },
          queue: { type: 'array', items: {
            type: 'object',
            additionalProperties: true,
            properties: {
              task_id: { type: 'integer', required: true },
              date: { type: 'string', required: true },
              start_time: { type: 'string', required: true },
              end_time: { type: 'string', required: true },
              priority: { type: 'string', required: true },
              reason: { type: 'string', required: true },
              status: QUEUE_STATUS,
            },
          } },
          rerun_task_ids: { type: 'array', items: { type: 'integer' } },
          state_dir: { type: 'string', required: true },
        },
      },
      render: renderFinalizeResult,
      presentationMeta: (_args, value) => value,
    },
    presentCall: () => ({ card: 'generic', title: '周计划 · 增量重排', kind: 'other' }),
    async execute(args, exec) {
      const state = await openStateDir(exec.agent === undefined ? undefined : String(exec.agent.id))
      await writeInputs(state, { tasksText: args.tasks_text, constraintsJson: args.constraints_json })

      const jarArgs = [
        '--mode', 'propose', '--incremental',
        '--input-dir', state.dataDir, '--output-dir', state.dir,
        '--json-stdout', '--quiet',
        ...modelArgs(args.model),
      ]
      if (args.only_task_ids !== undefined && args.only_task_ids.length > 0) {
        jarArgs.push('--only-task-ids', args.only_task_ids.join(','))
      }
      const raw = await runPlanner(jarArgs, exec.signal)
      const proposed = { ...raw, state_dir: state.dir } as unknown as ProposeResult
      const rerunIds: number[] = Array.isArray(proposed.stats?.rerun_task_ids)
        ? (proposed.stats.rerun_task_ids as number[])
        : []

      const previousDecisions = await readStateJson<DecisionEntry[]>(state, 'decisions.json') ?? []
      const previousByTask = new Map(previousDecisions.map(decision => [decision.task_id, decision]))
      const rerunSet = new Set(rerunIds)
      const kept = previousDecisions.filter(decision => !rerunSet.has(decision.task_id))

      const rerunPending = proposed.pending.filter(entry => rerunSet.has(entry.task_id))
      let merged = kept

      if (rerunPending.length > 0) {
        try {
          const asked = await ctx.userQuestions.ask({
            questions: confirmQuestions(rerunPending),
            ...exec.agent !== undefined ? { agent: exec.agent } : {},
            signal: exec.signal,
          })
          const now = new Date().toISOString()
          merged = [...kept, ...answersToDecisions(asked.answers, now)]
          await writeInputs(state, { decisions: merged })
        } catch (error) {
          const message = error instanceof Error ? error.message : String(error)
          return {
            ...proposed,
            rerun_task_ids: rerunIds,
            confirmation: 'unavailable',
            message: `未能进入界面确认（${message}）。重排结果已生成但未写入终表。`,
          }
        }
      } else {
        await writeInputs(state, { decisions: merged })
      }

      const result = await finalize(state, exec.signal)
      return {
        ...result,
        stats: {
          ...result.stats,
          ...proposed.stats,
          rerun_count: rerunIds.length,
        },
        queue: withTaskNames(queueWithStatus(proposed.pending, merged), args.tasks_text),
        rerun_task_ids: rerunIds,
      }
    },
  }))

  ctx.tools.register(defineTool({
    name: 'week_plan_validate',
    description:
      'Validate model-generated schedule suggestions against the three rule layers (schema, available_hours, '
      + 'business rules) plus overlap and daily-limit checks. Returns per-task errors with attribution '
      + '(model_error / input_problem / rule_too_strict) and global errors. The model should fix the '
      + 'suggestions based on the errors and re-validate, up to 3 attempts, then call week_plan_commit.',
    parameters: {
      ...PLANNER_INPUT_ARGS,
      suggestions: {
        type: 'array',
        required: true,
        description: 'Model-generated schedule suggestions. One object per task.',
        items: {
          type: 'object',
          additionalProperties: false,
          properties: {
            task_id: { type: 'integer', required: true },
            date: { type: 'string', required: true },
            start_time: { type: 'string', required: true },
            end_time: { type: 'string', required: true },
            priority: { type: 'string', required: true, enum: ['高', '中', '低'] },
            reason: { type: 'string', required: true },
          },
        },
      },
    },
    output: {
      schema: {
        type: 'object',
        additionalProperties: true,
        properties: {
          phase: { type: 'string', required: true },
          ok: { type: 'boolean', required: true },
          errors: { type: 'array', required: true },
          global_errors: { type: 'array', required: true },
          stats: { type: 'object', required: true, additionalProperties: true },
          state_dir: { type: 'string', required: true },
        },
      },
      render: renderValidateResult,
      presentationMeta: (_args, value) => value,
    },
    presentCall: () => ({ card: 'generic', title: '周计划 · 校验建议', kind: 'other' }),
    async execute(args, exec) {
      const state = await openStateDir(exec.agent === undefined ? undefined : String(exec.agent.id))
      await writeInputs(state, {
        tasksText: args.tasks_text,
        constraintsJson: args.constraints_json,
        suggestions: args.suggestions,
      })
      const raw = await runPlanner(
        ['--mode', 'validate', '--input-dir', state.dataDir, '--output-dir', state.dir,
          '--suggestions-file', `${state.dir}/suggestions.json`, '--json-stdout', '--quiet'],
        exec.signal,
      )
      return { ...raw, state_dir: state.dir }
    },
  }))

  ctx.tools.register(defineTool({
    name: 'week_plan_commit',
    description:
      'Commit the final model-generated suggestions: re-validates every suggestion (the engine never trusts '
      + 'the caller), writes only the user-CONFIRMED entries into schedule_final.json, records rejected '
      + 'decisions, and reports every invalid or missing suggestion in failures.json with attribution. '
      + 'The decisions must come from the user — ask with ask_user_question before calling this tool.',
    parameters: {
      ...PLANNER_INPUT_ARGS,
      suggestions: {
        type: 'array',
        required: true,
        description: 'Final model-generated suggestions (already validated with week_plan_validate).',
        items: {
          type: 'object',
          additionalProperties: false,
          properties: {
            task_id: { type: 'integer', required: true },
            date: { type: 'string', required: true },
            start_time: { type: 'string', required: true },
            end_time: { type: 'string', required: true },
            priority: { type: 'string', required: true, enum: ['高', '中', '低'] },
            reason: { type: 'string', required: true },
          },
        },
      },
      decisions: DECISION_SCHEMA,
    },
    output: {
      schema: {
        type: 'object',
        additionalProperties: true,
        properties: {
          phase: { type: 'string', required: true },
          schedule: { type: 'array', required: true },
          decisions: { type: 'array', required: true },
          undecided: { type: 'array', required: true },
          failures: { type: 'array', required: true },
          stats: { type: 'object', required: true, additionalProperties: true },
          conservation: { type: 'object', required: true, additionalProperties: true },
          state_dir: { type: 'string', required: true },
        },
      },
      render: renderFinalizeResult,
      presentationMeta: (_args, value) => value,
    },
    presentCall: () => ({ card: 'generic', title: '周计划 · 提交终表', kind: 'other' }),
    async execute(args, exec) {
      const state = await openStateDir(exec.agent === undefined ? undefined : String(exec.agent.id))
      await writeInputs(state, {
        tasksText: args.tasks_text,
        constraintsJson: args.constraints_json,
        suggestions: args.suggestions,
        decisions: args.decisions,
      })
      const raw = await runPlanner(
        ['--mode', 'commit', '--input-dir', state.dataDir, '--output-dir', state.dir,
          '--suggestions-file', `${state.dir}/suggestions.json`,
          '--decisions-file', `${state.dir}/decisions.json`,
          '--json-stdout', '--quiet'],
        exec.signal,
      )
      return { ...raw, state_dir: state.dir }
    },
  }))
}
