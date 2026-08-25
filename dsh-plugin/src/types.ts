/**
 * Shared wire types for the week-plan plugin (host <-> client).
 *
 * The host tools return these JSON values; `output.presentationMeta`
 * persists them on the tool/result frame so the client WeekView can
 * re-render the schedule without re-running the engine.
 * @module dsh-week-plan/types
 */

/** One schedule entry (matches the Java engine's ScheduleSuggestion JSON). */
export interface ScheduleEntry {
  task_id: number
  date: string
  start_time: string
  end_time: string
  priority: string
  reason: string
  /** 任务名称：host 从 tasks_text 注入的用户原文（界面展示用）。 */
  task_name?: string
}

/** One queue row: a validated suggestion plus the user's decision state. */
export interface QueueEntry extends ScheduleEntry {
  status: 'confirmed' | 'rejected' | 'undecided' | 'pending'
}

/** One decision on a queue entry. */
export interface DecisionEntry {
  task_id: number
  decision: 'confirmed' | 'rejected'
  decided_at?: string
}

/** One engine failure (matches failures.json). */
export interface FailureEntry {
  task_id: number
  attempts: number
  attribution: 'model_error' | 'input_problem' | 'rule_too_strict'
  evidence: string
  last_error: string
}

/** One final-table row (matches schedule_final.json). */
export interface FinalEntry extends ScheduleEntry {
  status: 'confirmed'
  decided_at: string
}

/** One engine run-log event (also mirrored to stderr as `[dsh-week-plan] ...`). */
export interface RunLogEntry {
  point: 'retry' | 'decision' | 'incremental' | 'summary' | 'llm_call' | 'model' | 'validate' | 'warn' | 'conservation'
  task_id?: number
  task_ids?: number[]
  attempt?: number
  action?: string
  total_calls?: number
  /** llm_call 节点的模型调用阶段（suggest / fix）。 */
  phase?: string
  /** llm_call 节点的本次调用序号。 */
  call_no?: number
  /** llm_call 节点是否为增量重跑调用。 */
  incremental?: boolean
  /** llm_call 节点的真实调用时间戳（ISO-8601）。 */
  timestamp?: string
  message: string
}

/** Stats block every engine mode reports. */
export interface WeekPlanStats {
  total_tasks?: number
  pending?: number
  confirmed?: number
  rejected?: number
  undecided?: number
  failed?: number
  locked?: number
  rerun_task_ids?: number[]
  /** 调度调用次数：初始建议 1 次/任务 + 每次重试 1 次（增量真伪的判据）。 */
  total_calls?: number
  /** 真实模型调用总次数（模型模式 = DeepSeek 调用次数；规则模式 = 0）。 */
  llm_total_calls?: number
  /** 按 task_id 的真实模型调用次数（验收：只有修改任务非零）。 */
  llm_calls_by_task?: Record<string, number>
  /** 本次请求的真实模型调用次数（= llm_total_calls 语义别名）。 */
  request_calls?: number
  /** JVM / session 级全局累计的真实模型调用次数（跨请求累计）。 */
  cumulative_calls?: number
  /** 重跑任务的模型调用次数。 */
  rerun_calls?: number
  /** 非重跑任务的模型调用次数（增量验收：必须为 0）。 */
  others_calls?: number
  /** 非重跑任务排期与本次运行前是否逐条一致（增量验收依据）。 */
  others_schedule_unchanged?: boolean
  /** 修改任务的前后原文（增量验收证据）。 */
  task_text_changes?: Array<{ task_id: number; before: string | null; after: string | null }>
  /** 增量重跑的任务数。 */
  rerun_count?: number
  [key: string]: unknown
}

/** Result of a propose run (pending queue, nothing written to the final table). */
export interface ProposeResult {
  phase: 'propose'
  pending: ScheduleEntry[]
  failures: FailureEntry[]
  stats: WeekPlanStats
  run_log?: RunLogEntry[]
  state_dir: string
  /** Set when interactive confirmation could not run (headless / aborted). */
  confirmation?: 'unavailable'
  message?: string
}

/** Result of a finalize / commit run (final table + decisions + failures). */
export interface FinalizeResult {
  phase: 'finalize' | 'commit'
  schedule: FinalEntry[]
  decisions: DecisionEntry[]
  undecided: number[]
  failures: FailureEntry[]
  stats: WeekPlanStats
  conservation: { ok: boolean; missing: number[]; duplicated: number[] }
  run_log?: RunLogEntry[]
  /** Full pending queue with per-entry decision state, for the WeekView. */
  queue?: QueueEntry[]
  rerun_task_ids?: number[]
  state_dir: string
}

/** Result of a model-suggestion validation run (errors feed back to the model). */
export interface ValidateResult {
  phase: 'validate'
  ok: boolean
  errors: Array<{ task_id: number; attribution: string; messages: string[] }>
  global_errors: string[]
  stats: { total: number; invalid: number }
  state_dir: string
}

/** Everything the client WeekView understands. */
export type WeekPlanMeta = ProposeResult | FinalizeResult | ValidateResult
