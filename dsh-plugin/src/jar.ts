/**
 * Java planner subprocess bridge.
 *
 * Runs the fat jar in one of the engine modes (propose / finalize /
 * validate / commit) with --json-stdout --quiet and parses the UTF-8
 * JSON result from stdout. The jar writes its result files into the
 * per-session state dir passed as --output-dir.
 * @module dsh-week-plan/jar
 */

import { execFile } from 'node:child_process'
import { existsSync } from 'node:fs'
import { promisify } from 'node:util'
import { fileURLToPath } from 'node:url'

const execFileAsync = promisify(execFile)

/** Fat jar path; override with DSH_PLANNER_JAR. Default: ../target/dsh-planner.jar next to the repo. */
export const JAR_PATH = process.env.DSH_PLANNER_JAR
  ?? fileURLToPath(new URL('../../target/dsh-planner.jar', import.meta.url))

/** Java executable; override with DSH_JAVA_BIN. */
export const JAVA_BIN = process.env.DSH_JAVA_BIN ?? 'java'

/**
 * Run one engine mode and return the parsed JSON result.
 *
 * The engine logs `[dsh-week-plan] ...` lines on stderr (retry / decision /
 * incremental / summary nodes) — stdout stays a single JSON line. Every
 * stderr line is forwarded here so the `dsh web` server console shows the
 * same events the UI reads from the result's `run_log`.
 * @param args - jar arguments (mode, dirs, flags).
 * @param signal - abort signal forwarded to the subprocess.
 */
export async function runPlanner(
  args: string[],
  signal?: AbortSignal,
): Promise<Record<string, unknown>> {
  if (!existsSync(JAR_PATH)) {
    throw new Error(
      `[dsh-week-plan] 找不到引擎 jar：${JAR_PATH}。`
      + '请先用 `mvn package -DskipTests` 构建引擎，'
      + '并设置环境变量 DSH_PLANNER_JAR 指向 target/dsh-planner.jar。',
    )
  }
  const { stdout, stderr } = await execFileAsync(
    JAVA_BIN,
    ['-jar', JAR_PATH, ...args],
    {
      signal,
      maxBuffer: 10 * 1024 * 1024, // 10 MB
      timeout: 120_000,
      windowsHide: true,
      encoding: 'utf8',
    },
  )
  if (stderr !== undefined && stderr.trim() !== '') {
    for (const line of stderr.split(/\r?\n/)) {
      if (line.trim() !== '') console.error(`[dsh-week-plan] ${line.trim()}`)
    }
  }
  const trimmed = stdout.trim()
  if (!trimmed) throw new Error('Java planner produced no output')
  return JSON.parse(trimmed) as Record<string, unknown>
}
