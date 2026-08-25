/**
 * Plain stylesheet for the WeekView, injected once per document at
 * mount (the standalone build does not use CSS Modules).
 */
export const WEEK_VIEW_CSS = `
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
`
