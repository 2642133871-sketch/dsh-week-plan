/**
 * WeekView: 周历视图 + 失败看板。
 *
 * Derives the latest week-plan tool result from the session snapshot
 * (tool-result nodes whose call name starts with week_plan_ and whose
 * presentationMeta carries the structured result), then renders a
 * 7-column calendar of queue entries (confirmed / pending / rejected)
 * plus the failure list with attribution.
 */

import { useEffect, useMemo } from 'react'
import type { ConversationSnapshot, ToolCallBlock, ToolResultNode } from '@deepseek-ai/dsh-client-runtime/client'
import type { RunLogEntry, WeekPlanMeta } from '../types.ts'
import { WEEK_VIEW_CSS } from './styles.ts'

/** Props slice the WeekView uses; the slot system supplies the full share kit. */
export interface WeekViewProps {
  useSession: <T>(selector: (snapshot: ConversationSnapshot) => T) => T
}

const DAY_NAMES = ['周一', '周二', '周三', '周四', '周五', '周六', '周日']

/** Concise labels per task (the engine meta carries only task_id + long reason text). */
const TASK_NAMES: Record<number, string> = {
  1: '供应商电话会',
  2: '客户报价单',
  3: '写周报',
  4: '健身',
  5: '学新框架文档',
  6: '审阅合同',
  7: '补交报销',
  8: '整理书房',
  9: '学英语',
  10: '妈妈生日准备',
  11: '项目方案',
  12: '大扫除',
}

function taskName(taskId: number): string {
  return TASK_NAMES[taskId] ?? `任务 ${taskId}`
}

const ATTRIBUTION_LABEL: Record<string, string> = {
  model_error: '模型建议不合规',
  input_problem: '输入信息不足/矛盾',
  rule_too_strict: '规则过严排不进',
}

interface QueueEntry {
  task_id: number
  date: string
  start_time: string
  end_time: string
  priority: string
  reason: string
  /** 用户输入的任务名称（host 从 tasks_text 注入；缺省回退到内置简称）。 */
  task_name?: string
  status: 'confirmed' | 'rejected' | 'undecided' | 'pending'
}

interface FailureEntry {
  task_id: number
  attempts: number
  attribution: string
  evidence: string
  last_error: string
}

interface WeekPlanData {
  queue: QueueEntry[]
  failures: FailureEntry[]
  summary: string
  /** 引擎调度调用次数（总调用次数，增量真伪的判据）。 */
  calls?: number
  /** 本次增量重跑的任务编号。 */
  rerunIds?: number[]
  /** 运行日志事件（retry / decision / incremental / summary）。 */
  runLog: RunLogEntry[]
}

function isWeekPlanMeta(value: unknown): value is WeekPlanMeta {
  if (value === null || typeof value !== 'object') return false
  const phase = (value as { phase?: unknown }).phase
  return phase === 'propose' || phase === 'finalize' || phase === 'commit' || phase === 'validate'
}

/** Walk one tool lifecycle (root + nested) for the latest week-plan result meta. */
function scanBlock(block: ToolCallBlock, best: { seq: number; data: WeekPlanData } | null): { seq: number; data: WeekPlanData } | null {
  let current = best
  const visit = (candidate: ToolCallBlock): void => {
    if ('kind' in candidate && candidate.kind === 'tool-result') {
      const node = candidate as ToolResultNode
      const name = node.call?.name ?? ''
      if (name.startsWith('week_plan_') && isWeekPlanMeta(node.meta)) {
        const data = toWeekPlanData(node.meta)
        if (current === null || node.seq > current.seq) current = { seq: node.seq, data }
      }
    }
    for (const child of candidate.subCalls) visit(child)
  }
  visit(block)
  return current
}

/** Convert one engine meta payload into the view model. */
function toWeekPlanData(meta: WeekPlanMeta): WeekPlanData {
  if (meta.phase === 'validate') {
    const failures: FailureEntry[] = meta.errors.map(error => ({
      task_id: error.task_id,
      attempts: 0,
      attribution: error.attribution,
      evidence: '',
      last_error: error.messages.join('; '),
    }))
    return { queue: [], failures, summary: `模型建议校验：${meta.ok ? '通过' : `${meta.errors.length} 条有误`}` }
  }

  const failures = meta.failures as FailureEntry[]

  let queue: QueueEntry[] = []
  if (meta.phase === 'propose') {
    queue = (meta.pending ?? []).map(entry => ({ ...entry, status: 'pending' }))
  } else if (Array.isArray(meta.queue) && meta.queue.length > 0) {
    queue = meta.queue as QueueEntry[]
  } else {
    const confirmed = new Set((meta.schedule ?? []).map(entry => entry.task_id))
    const decided = new Map((meta.decisions ?? []).map(decision => [decision.task_id, decision.decision]))
    const pending = (meta as unknown as { pending?: QueueEntry[] }).pending ?? []
    queue = pending.map(entry => ({
      ...entry,
      status: confirmed.has(entry.task_id) ? 'confirmed' : decided.get(entry.task_id) ?? 'undecided',
    }))
  }

  const confirmed = queue.filter(entry => entry.status === 'confirmed').length
  const stats = (meta as { stats?: Record<string, unknown> }).stats ?? {}
  const calls = typeof stats.total_calls === 'number' ? stats.total_calls : undefined
  const rerunIds = Array.isArray(stats.rerun_task_ids)
    ? (stats.rerun_task_ids as number[])
    : undefined
  const runLog = Array.isArray((meta as { run_log?: unknown }).run_log)
    ? ((meta as { run_log: RunLogEntry[] }).run_log)
    : []
  const extras: string[] = []
  if (calls !== undefined) extras.push(`引擎调用 ${calls} 次`)
  if (rerunIds !== undefined && rerunIds.length > 0) extras.push(`仅重跑 ${rerunIds.join(',')}`)
  const summary = (meta.phase === 'propose'
    ? `待确认 ${queue.length} 条 · 失败 ${failures.length} 条`
    : `已确认 ${confirmed} 条 · 拒绝 ${queue.filter(entry => entry.status === 'rejected').length} 条 · 失败 ${failures.length} 条`)
    + (extras.length > 0 ? ` · ${extras.join(' · ')}` : '')

  return { queue, failures, summary, calls, rerunIds, runLog }
}

/** Collect the latest week-plan data from the whole conversation. */
function collect(snapshot: ConversationSnapshot): WeekPlanData | null {
  let best: { seq: number; data: WeekPlanData } | null = null
  for (const node of snapshot.chat.nodes.values()) {
    if (node.kind !== 'tool-call') continue
    const root = node.data.root
    if (root === undefined) continue
    best = scanBlock(root, best)
  }
  return best === null ? null : best.data
}

/** Format a Date as a local `YYYY-MM-DD` key (never toISOString: a local
 *  midnight in non-UTC zones converts to the previous UTC day and shifts
 *  every column one day earlier). */
function toDateKey(date: Date): string {
  const y = date.getFullYear()
  const m = String(date.getMonth() + 1).padStart(2, '0')
  const d = String(date.getDate()).padStart(2, '0')
  return `${y}-${m}-${d}`
}

function mondayOf(date: string): string {
  const parsed = new Date(`${date}T00:00:00`)
  if (Number.isNaN(parsed.getTime())) return date
  const day = (parsed.getDay() + 6) % 7 // 0 = Monday
  parsed.setDate(parsed.getDate() - day)
  return toDateKey(parsed)
}

function addDays(date: string, delta: number): string {
  const parsed = new Date(`${date}T00:00:00`)
  parsed.setDate(parsed.getDate() + delta)
  return toDateKey(parsed)
}

function todayKey(): string {
  return toDateKey(new Date())
}

export function WeekView({ useSession }: WeekViewProps): React.JSX.Element {
  useEffect(() => {
    if (document.querySelector('style[data-dsh-weekplan]') !== null) return
    const tag = document.createElement('style')
    tag.dataset.dshWeekplan = '1'
    tag.textContent = WEEK_VIEW_CSS
    document.head.appendChild(tag)
  }, [])

  const data = useSession(snapshot => collect(snapshot))

  const days = useMemo(() => {
    const dates = data?.queue.map(entry => entry.date).filter((date): date is string => typeof date === 'string') ?? []
    if (dates.length === 0) return null
    const start = mondayOf(dates.slice().sort()[0])
    return DAY_NAMES.map((name, index) => ({ name, date: addDays(start, index) }))
  }, [data])

  if (data === null) {
    return (
      <div className="dsh-weekplan-root">
        <div className="dsh-weekplan-empty">
          还没有排期结果。在对话中让模型调用「周计划」工具生成排期，
          生成后这里会显示周历视图与失败看板。
        </div>
      </div>
    )
  }

  const byDate = new Map<string, QueueEntry[]>()
  for (const entry of data.queue) {
    const list = byDate.get(entry.date) ?? []
    list.push(entry)
    byDate.set(entry.date, list)
  }

  return (
    <div className="dsh-weekplan-root">
      <h2 className="dsh-weekplan-title">周计划</h2>
      <p className="dsh-weekplan-subtitle">{data.summary}</p>

      {days !== null && (
        <div className="dsh-weekplan-grid">
          {days.map(day => (
            <div key={day.date} className={`dsh-weekplan-day${day.date === todayKey() ? ' is-today' : ''}`}>
              <div className="dsh-weekplan-dayname">{day.name} {day.date.slice(5)}</div>
              {(byDate.get(day.date) ?? []).map(entry => (
                <div key={entry.task_id} className={`dsh-weekplan-event is-${entry.status}`}>
                  <div className="dsh-weekplan-event-task" title={entry.task_name ?? `任务 ${entry.task_id}`}>
                    {entry.task_name ?? taskName(entry.task_id)} · {entry.priority}
                  </div>
                  <div className="dsh-weekplan-event-time">{entry.start_time}–{entry.end_time}</div>
                </div>
              ))}
            </div>
          ))}
        </div>
      )}

      <h3 className="dsh-weekplan-section-title">失败任务（{data.failures.length}）</h3>
      {data.failures.length === 0
        ? <div className="dsh-weekplan-empty">没有失败任务。</div>
        : data.failures.map(failure => (
          <div key={failure.task_id} className="dsh-weekplan-failure">
            <div className="dsh-weekplan-failure-head">
              任务 {failure.task_id} ·
              <span className={`dsh-weekplan-attribution-${failure.attribution}`}>
                {' '}{ATTRIBUTION_LABEL[failure.attribution] ?? failure.attribution}
              </span>
              {' '}· 尝试 {failure.attempts} 次
            </div>
            <div>{failure.last_error}</div>
            {failure.evidence !== '' && <div className="dsh-weekplan-evidence">原文：{failure.evidence}</div>}
          </div>
        ))}

      {data.runLog.length > 0 && (
        <>
          <h3 className="dsh-weekplan-section-title">运行日志（{data.runLog.length}）</h3>
          <div className="dsh-weekplan-log">
            {data.runLog.map((entry, index) => (
              <div key={index} className="dsh-weekplan-log-row">
                <span className="dsh-weekplan-log-point">{entry.point}</span>
                <span>{entry.message}</span>
              </div>
            ))}
          </div>
        </>
      )}
    </div>
  )
}
