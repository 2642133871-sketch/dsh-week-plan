/**
 * Standalone build for the week-plan plugin.
 *
 * Produces the two artifacts the harness loader expects:
 *
 * - lib/index.js   host half (ESM): all @deepseek-ai/* imports stay
 *                  external and resolve against the installing profile.
 * - lib/client.js  browser half (CJS closure factory): calls
 *                  window.__ModuleLoader__.load({ id, factory }) with
 *                  the shell baseline (react, cordis, runtime, slots,
 *                  primitives) left as external require()s — the same
 *                  contract packages/client/tsdown.client.ts emits.
 *
 * Uses the local esbuild JS API by default so the package resolves the
 * correct platform binary itself. DSH_ESBUILD_BIN can explicitly override
 * that behavior for hosts that provide a native executable.
 */

import { execFileSync } from 'node:child_process'
import { mkdirSync } from 'node:fs'
import { dirname, resolve } from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'

const here = dirname(fileURLToPath(import.meta.url))

const PLUGIN_ID = 'dsh-week-plan'

const HOST_ARGS = [
  resolve(here, 'src/index.ts'),
  '--bundle',
  '--format=esm',
  '--platform=node',
  '--target=node20',
  '--external:@deepseek-ai/*',
  `--outfile=${resolve(here, 'lib/index.js')}`,
]

const CLIENT_ARGS = [
  resolve(here, 'src/client/index.ts'),
  '--bundle',
  '--format=cjs',
  '--platform=browser',
  '--target=es2022',
  '--jsx=automatic',
  '--external:react',
  '--external:react/jsx-runtime',
  '--external:react-dom',
  '--external:react-dom/client',
  '--external:@deepseek-ai/*',
  '--define:process.env.NODE_ENV="production"',
  `--banner:js=window.__ModuleLoader__.load({ id: ${JSON.stringify(PLUGIN_ID)}, factory: (require) => { var module = { exports: {} }; var exports = module.exports;`,
  '--footer:js=return module.exports; } });',
  `--outfile=${resolve(here, 'lib/client.js')}`,
]

/** Use an explicitly supplied native binary when a host needs one. */
function findNativeBinary() {
  const explicit = process.env.DSH_ESBUILD_BIN
  if (explicit) return explicit
  return undefined
}

async function runViaJsApi() {
  const candidates = [
    process.env.DSH_ESBUILD,
    'esbuild',
    resolve(here, 'node_modules/esbuild/lib/main.js'),
  ].filter(Boolean)
  let esbuild
  for (const candidate of candidates) {
    try {
      // Absolute Windows paths must be file:// URLs for dynamic import.
      const specifier = candidate.startsWith('file:') || !candidate.startsWith('.') && !candidate.includes('/') && !candidate.includes('\\')
        ? candidate
        : pathToFileURL(candidate).href
      esbuild = await import(specifier)
      break
    } catch {
      // try the next candidate
    }
  }
  if (esbuild === undefined) {
    throw new Error('esbuild not found; install it locally or set DSH_ESBUILD / DSH_ESBUILD_BIN')
  }
  await esbuild.build({
    entryPoints: [resolve(here, 'src/index.ts')],
    outfile: resolve(here, 'lib/index.js'),
    bundle: true,
    format: 'esm',
    platform: 'node',
    target: 'node20',
    external: ['@deepseek-ai/*'],
  })
  await esbuild.build({
    entryPoints: [resolve(here, 'src/client/index.ts')],
    outfile: resolve(here, 'lib/client.js'),
    bundle: true,
    format: 'cjs',
    platform: 'browser',
    target: 'es2022',
    jsx: 'automatic',
    external: ['react', 'react/jsx-runtime', 'react-dom', 'react-dom/client', '@deepseek-ai/*'],
    define: { 'process.env.NODE_ENV': '"production"' },
    banner: {
      js: `window.__ModuleLoader__.load({ id: ${JSON.stringify(PLUGIN_ID)}, factory: (require) => { var module = { exports: {} }; var exports = module.exports;`,
    },
    footer: { js: 'return module.exports; } });' },
  })
}

mkdirSync(resolve(here, 'lib'), { recursive: true })

const native = findNativeBinary()
if (native !== undefined) {
  console.log(`[dsh-week-plan] using ${native}`)
  execFileSync(native, HOST_ARGS, { stdio: 'inherit' })
  execFileSync(native, CLIENT_ARGS, { stdio: 'inherit' })
} else {
  console.log('[dsh-week-plan] native esbuild not found; falling back to the JS API')
  await runViaJsApi()
}

console.log(`[dsh-week-plan] built lib/index.js and lib/client.js (${PLUGIN_ID})`)
