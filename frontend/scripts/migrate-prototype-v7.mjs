import { readFile, mkdir, writeFile } from 'node:fs/promises'
import { gunzipSync } from 'node:zlib'
import { dirname, extname, join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { applyResultReport } from './prototype-result-adapter.mjs'

const sourcePath = process.argv[2]
const verifyOnly = process.argv.includes('--verify')

if (!sourcePath) {
  throw new Error(
    'Usage: node scripts/migrate-prototype-v7.mjs <offline-prototype.html> [--verify]',
  )
}

const frontendRoot = dirname(dirname(fileURLToPath(import.meta.url)))
const html = await readFile(sourcePath, 'utf8')

function embeddedScript(type) {
  const match = html.match(new RegExp(`<script type="${type}">\\s*([\\s\\S]*?)\\s*<\\/script>`))
  if (!match) throw new Error(`Missing embedded script: ${type}`)
  return match[1]
}

const template = JSON.parse(embeddedScript('__bundler/template'))
const manifest = JSON.parse(embeddedScript('__bundler/manifest'))
const externalResources = JSON.parse(embeddedScript('__bundler/ext_resources'))

function templateScriptById(id) {
  const match = template.match(
    new RegExp(`<script type="text/plain" id="${id}">([\\s\\S]*?)<\\/script>`),
  )
  if (!match) throw new Error(`Missing prototype source: ${id}`)
  return match[1]
}

function decodedResource(id) {
  const entry = manifest[id]
  if (!entry?.data) throw new Error(`Missing bundled resource: ${id}`)
  const bytes = Buffer.from(entry.data, 'base64')
  return entry.compressed ? gunzipSync(bytes) : bytes
}

const verifiedFiles = []
const mismatchedFiles = []

async function write(relativePath, value) {
  const target = join(frontendRoot, relativePath)
  if (verifyOnly) {
    try {
      const actual = await readFile(target)
      const expected = Buffer.isBuffer(value) ? value : Buffer.from(value)
      if (actual.equals(expected)) verifiedFiles.push(relativePath)
      else mismatchedFiles.push(relativePath)
    } catch {
      mismatchedFiles.push(relativePath)
    }
    return
  }
  await mkdir(dirname(target), { recursive: true })
  await writeFile(target, value)
}

const styleBlocks = [...template.matchAll(/<style[^>]*>([\s\S]*?)<\/style>/gi)].map(
  (match) => match[1],
)
let prototypeCss = styleBlocks.join('\n\n')
const cssResourceIds = [...prototypeCss.matchAll(/url\(["']?([0-9a-f-]{36})["']?\)/gi)].map(
  (match) => match[1],
)

for (const id of new Set(cssResourceIds)) {
  const entry = manifest[id]
  if (!entry) throw new Error(`CSS resource is absent from manifest: ${id}`)
  const extension = entry.mime === 'font/woff2' ? '.woff2' : extname(id) || '.bin'
  const publicPath = `/assets/fonts/${id}${extension}`
  await write(`public${publicPath}`, decodedResource(id))
  prototypeCss = prototypeCss.replaceAll(id, publicPath)
}

await write('src/app/styles/prototype-v7.css', prototypeCss)

for (const { id: filename, uuid } of externalResources) {
  await write(`public/assets/images/${filename}`, decodedResource(uuid))
}

const imageSlotResource = Object.keys(manifest)
  .filter((id) => manifest[id]?.mime?.includes('javascript'))
  .map((id) => [id, decodedResource(id).toString('utf8')])
  .find(([, source]) => source.includes("customElements.define('image-slot'"))

if (!imageSlotResource) throw new Error('The bundled <image-slot> implementation was not found')

await write(
  'src/shared/ui/prototype-image-slot.ts',
  [
    '// @ts-nocheck -- bundled custom element preserved verbatim for prototype parity.',
    '/* eslint-disable */',
    imageSlotResource[1],
    '',
  ].join('\n'),
)

const inlineScripts = [...template.matchAll(/<script([^>]*)>([\s\S]*?)<\/script>/gi)]
  .filter((match) => !match[1].trim())
  .map((match) => match[2])
const dataSource = inlineScripts.find((script) => script.includes('window.LF_DATA'))
if (!dataSource) throw new Error('Prototype data source was not found')

await write(
  'src/entities/prototype-data.ts',
  [
    '// Generated from the supplied v7 prototype. Keep values unchanged for visual parity.',
    "const prototypeWindow = window as unknown as Window & Record<string, any>",
    dataSource.replaceAll('window.', 'prototypeWindow.'),
    'export {}',
    '',
  ].join('\n'),
)

let designSystemSource = templateScriptById('lf-components')
designSystemSource = designSystemSource
  .replace(/^\s*\(function\(\)\{var NS=\{\};/, 'const NS: Record<string, any> = {};')
  .replace(/window\.앞서가게DS=NS;\}\)\(\);\s*$/, 'export const PrototypeDS = NS;')

await write(
  'src/shared/ui/prototype-design-system.tsx',
  [
    '// @ts-nocheck -- mechanically preserved v7 component behavior; typed at the module boundary.',
    '/* eslint-disable */',
    "import React from 'react'",
    "const LFASSET = (name: string) => `/assets/images/${name}`",
    designSystemSource,
    '',
  ].join('\n'),
)

await write(
  'src/shared/lib/prototype-runtime.ts',
  [
    "import '@/shared/ui/prototype-image-slot'",
    "import { PrototypeDS } from '@/shared/ui/prototype-design-system'",
    '',
    'export const prototypeWindow = window as unknown as Window & Record<string, any>',
    'export const DS = PrototypeDS',
    'prototypeWindow.앞서가게DS = PrototypeDS',
    'prototypeWindow.DS = PrototypeDS',
    '',
    "export const A = (name: string) => `/assets/images/${name}`",
    '',
  ].join('\n'),
)

const screenSource = templateScriptById('lf-screens')
const screenLines = screenSource.split('\n')
const modulePrefix = [
  '// @ts-nocheck -- mechanically preserved v7 screen behavior; typed at the app boundary.',
  '/* eslint-disable */',
  "import React from 'react'",
  "import { A, DS, prototypeWindow } from '@/shared/lib/prototype-runtime'",
  'const LFASSET = A;',
  '',
].join('\n')

function sourceRange(start, end) {
  return screenLines.slice(start - 1, end).join('\n').replaceAll('window.', 'prototypeWindow.')
}

function applyDashboardInsights(source) {
  const titleIndex = source.indexOf('지난 1년과 앞으로 1년, 나란히 보기')
  const blockStart = source.lastIndexOf('            {has ? (', titleIndex)
  const closingMarker = '\n            ) : null}'
  const blockEnd = source.indexOf(closingMarker, titleIndex)

  if (titleIndex < 0 || blockStart < 0 || blockEnd < 0) {
    throw new Error('Could not locate the v7 dash-plan chart block')
  }

  return `${source.slice(0, blockStart)}            {has ? <PrototypeDashboardInsights /> : null}${source.slice(blockEnd + closingMarker.length)}`
}

const screenModules = [
  ['shell.tsx', 11, 197],
  ['scenario-editor.tsx', 198, 422],
  ['simulation-result.tsx', 423, 1434],
  ['onboarding.tsx', 1435, 2931],
  ['diagnostics.tsx', 2932, 5277],
  ['simulation.tsx', 5278, 8116],
  ['alerts.tsx', 8117, 8386],
  ['audit-screens.tsx', 8387, 8717],
  ['layout.tsx', 8718, 8783],
]

for (const [filename, start, end] of screenModules) {
  const isDiagnostics = filename === 'diagnostics.tsx'
  const isSimulationResult = filename === 'simulation-result.tsx'
  let prefix = modulePrefix
  let source = sourceRange(start, end)

  if (isDiagnostics) {
    prefix = prefix.replace(
      "import React from 'react'",
      "import React from 'react'\nimport { PrototypeDashboardInsights } from '@/features/dashboard/PrototypeDashboardInsights'",
    )
    source = applyDashboardInsights(source)
  }
  if (isSimulationResult) {
    prefix = prefix.replace(
      "import React from 'react'",
      "import React from 'react'\nimport { PrototypeResultReport } from '@/features/result-comparison'",
    )
    source = applyResultReport(source)
  }
  await write(`src/pages/ui/${filename}`, `${prefix}${source}\n`)
}

let appSource = sourceRange(8784, 9104)
appSource = appSource
  .replace(/^\s*\(function \(\) \{/, '')
  .replace(/\s*ReactDOM\.createRoot\([\s\S]*?\);\s*\}\)\(\);\s*$/, '\n')
  .replace('function App() {', 'export function PrototypeV7App() {')

const appPrefix = [
  '// @ts-nocheck -- faithful controller migration; public component boundary is TypeScript.',
  '/* eslint-disable */',
  "import React from 'react'",
  "import '@/entities/prototype-data'",
  "import '@/pages'",
  "import { DS, prototypeWindow } from '@/shared/lib/prototype-runtime'",
  '',
].join('\n')

await write('src/app/prototype/PrototypeV7App.tsx', `${appPrefix}${appSource}\n`)
await write(
  'src/pages/index.ts',
  [
    "import './ui/shell'",
    "import './ui/scenario-editor'",
    "import './ui/simulation-result'",
    "import './ui/onboarding'",
    "import './ui/diagnostics'",
    "import './ui/simulation'",
    "import './ui/alerts'",
    "import './ui/audit-screens'",
    "import './ui/layout'",
    '',
  ].join('\n'),
)

const keyframeNames = new Set(
  [...prototypeCss.matchAll(/@keyframes\s+([A-Za-z_][\w-]*)/g)].map((match) => match[1]),
)
const animationNames = new Set(
  [
    ...[...prototypeCss.matchAll(/animation(?:-name)?\s*:\s*([A-Za-z_][\w-]*)/g)].map(
      (match) => match[1],
    ),
    ...[
      ...[designSystemSource, screenSource]
        .join('\n')
        .matchAll(/animation\s*:\s*['"]([A-Za-z_][\w-]*)/g),
    ].map((match) => match[1]),
  ]
    .filter((name) => !['none', 'var', 'inherit', 'initial', 'unset'].includes(name)),
)
const missingKeyframes = [...animationNames].filter((name) => !keyframeNames.has(name))

if (missingKeyframes.length) {
  throw new Error(`Missing animation keyframes: ${missingKeyframes.join(', ')}`)
}

if (mismatchedFiles.length) {
  throw new Error(`Prototype parity check failed:\n${mismatchedFiles.join('\n')}`)
}

console.log(
  JSON.stringify(
    {
      mode: verifyOnly ? 'verify' : 'write',
      templateCharacters: template.length,
      cssCharacters: prototypeCss.length,
      fonts: new Set(cssResourceIds).size,
      images: externalResources.length,
      customElements: 1,
      screenModules: screenModules.length,
      keyframes: keyframeNames.size,
      usedAnimations: animationNames.size,
      verifiedFiles: verifyOnly ? verifiedFiles.length : undefined,
    },
    null,
    2,
  ),
)
