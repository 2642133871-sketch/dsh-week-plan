/**
 * Browser half of the week-plan plugin: the 周计划 conversation view tab.
 *
 * Registers one 'conversation.view' list entry. The component derives the
 * week calendar and the failure board from the latest week_plan_* tool
 * result in the session (the structured value rides presentationMeta on
 * the tool/result node, so no re-computation and no network call).
 * @module dsh-week-plan/client
 */

import type { ClientContext } from '@deepseek-ai/dsh-client-runtime/client'
import { WeekView } from './WeekView.tsx'

export const name = 'week-plan'
export const inject = ['slots']

export function apply(ctx: ClientContext): void {
  ctx.slots.inject('conversation.view', () => ctx.slots.register(
    { name: 'conversation.view', id: 'week-plan', label: '周计划' },
    WeekView,
  ))
}
