/**
 * Per-agent state directory management.
 *
 * Each live agent owns one state dir under the OS temp dir; every tool
 * call in the same session writes its inputs there and the jar writes
 * pending.json / decisions.json / schedule_final.json / failures.json
 * next to them, so the two-phase propose -> confirm -> finalize flow
 * shares state without touching the user's workspace.
 * @module dsh-week-plan/state
 */

import { mkdir, readFile, writeFile } from 'node:fs/promises'
import { tmpdir } from 'node:os'
import { join } from 'node:path'

export interface StateDir {
  /** State root (jar --output-dir). */
  dir: string
  /** Input root (jar --input-dir): tasks.txt + constraints.json live here. */
  dataDir: string
}

/** Inputs one tool call may stage before running the jar. */
export interface StateInputs {
  tasksText?: string
  constraintsJson?: string
  suggestions?: unknown
  decisions?: unknown
}

/**
 * Open (create) the state dir for one agent.
 * @param agentId - live agent id; undefined falls back to a shared default dir.
 */
export async function openStateDir(agentId: string | undefined): Promise<StateDir> {
  const key = sanitize(agentId ?? 'default')
  const dir = join(tmpdir(), 'dsh-week-plan', key)
  const dataDir = join(dir, 'data')
  await mkdir(dataDir, { recursive: true })
  return { dir, dataDir }
}

/** Stage input files into the state dir. */
export async function writeInputs(state: StateDir, inputs: StateInputs): Promise<void> {
  if (inputs.tasksText !== undefined) {
    await writeFile(join(state.dataDir, 'tasks.txt'), inputs.tasksText, 'utf8')
  }
  if (inputs.constraintsJson !== undefined) {
    await writeFile(join(state.dataDir, 'constraints.json'), inputs.constraintsJson, 'utf8')
  }
  if (inputs.suggestions !== undefined) {
    await writeFile(join(state.dir, 'suggestions.json'), JSON.stringify(inputs.suggestions), 'utf8')
  }
  if (inputs.decisions !== undefined) {
    await writeFile(join(state.dir, 'decisions.json'), JSON.stringify(inputs.decisions), 'utf8')
  }
}

/** Read an optional JSON file from the state dir; missing file yields undefined. */
export async function readStateJson<T>(state: StateDir, fileName: string): Promise<T | undefined> {
  try {
    const text = await readFile(join(state.dir, fileName), 'utf8')
    return JSON.parse(text) as T
  } catch {
    return undefined
  }
}

/** Strip anything that is not safe in a path segment. */
function sanitize(value: string): string {
  return value.replace(/[^A-Za-z0-9_-]/g, '_').slice(0, 128) || 'default'
}
