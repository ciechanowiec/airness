// The gates this package ships. Each one judges one member at a time; `node-gate` runs each in every
// declared node project through `airness-node gate <id> --result <file>`.

import { pinnedBrowsersReady } from '#src/browser/pinned-browsers'
import { hasScriptSources, isBrowserApp } from '#src/facets'
import { type GateContext, type GateResult, notApplicable } from '#src/gate-result'
import { installScripts } from '#src/install/gate-install-scripts'
import { npmInventory } from '#src/install/gate-npm-inventory'
import { npmSbom } from '#src/install/gate-npm-sbom'
import { releaseAge } from '#src/install/gate-release-age'
import { wiring } from '#src/install/gate-wiring'
import { architecture } from '#src/lint/gate-architecture'
import { biome } from '#src/lint/gate-biome'
import { configReferences } from '#src/lint/gate-config-references'
import { css } from '#src/lint/gate-css'
import { eslint } from '#src/lint/gate-eslint'
import { javascriptAllowlist } from '#src/lint/gate-javascript-allowlist'
import { knip } from '#src/lint/gate-knip'
import { oxlint } from '#src/lint/gate-oxlint'
import { sourceRules } from '#src/lint/gate-source-rules'
import { tailwindTokens } from '#src/lint/gate-tailwind-tokens'
import { typeCoverage } from '#src/lint/gate-type-coverage'
import { types } from '#src/lint/gate-types'
import type { Member } from '#src/project'
import { build } from '#src/run/gate-build'
import { bundle } from '#src/run/gate-bundle'
import { endToEnd } from '#src/run/gate-e2e'
import { generated } from '#src/run/gate-generated'
import { image } from '#src/run/gate-image'
import { tests } from '#src/run/gate-tests'

/** One gate: its stable id, what it checks, and the rule it applies to one member. */
export interface Gate {
  /** Stable identifier, which the result file repeats. */
  readonly id: string
  /** What the gate checks, shown in the build log. */
  readonly title: string
  readonly run: (member: Member, context: GateContext) => GateResult | Promise<GateResult>
}

// A gate that judges code, which a member keeping no script source of its own, such as a stylesheet-only tooling
// project beside a Java application, has nothing for: it would otherwise fail on a tsconfig.json the member has no
// use for, or report the harness's pinned configuration as an unused file.
const forScripts =
  (run: Gate['run']): Gate['run'] =>
  (member: Member, context: GateContext): GateResult | Promise<GateResult> =>
    hasScriptSources(member)
      ? run(member, context)
      : notApplicable(`${member.path} holds no JavaScript or TypeScript source of its own`)

// The pinned browsers the end-to-end suite runs in, asked for early in Extended verification, since the suite itself
// starts only after every other phase has run.
const browserImage = (member: Member): GateResult =>
  isBrowserApp(member) ? pinnedBrowsersReady(member) : notApplicable(`${member.path} is not a browser application`)

/** Every gate this package ships, in the order the parent binds them. */
export const GATES: readonly Gate[] = [
  { id: 'wiring', title: 'harness wiring', run: wiring },
  { id: 'types', title: 'strict type check', run: forScripts(types) },
  { id: 'biome', title: 'formatting and fast lint', run: biome },
  { id: 'oxlint', title: 'native JavaScript and TypeScript rules', run: oxlint },
  { id: 'eslint', title: 'type-aware lint', run: forScripts((member: Member): GateResult => eslint(member)) },
  { id: 'source-rules', title: 'source rules', run: sourceRules },
  { id: 'config-refs', title: 'config references', run: configReferences },
  { id: 'javascript-allowlist', title: 'no hand-written JavaScript', run: javascriptAllowlist },
  { id: 'css', title: 'style sheets', run: css },
  { id: 'tailwind-tokens', title: 'token-bound Tailwind values', run: tailwindTokens },
  { id: 'arch', title: 'module architecture', run: forScripts(architecture) },
  { id: 'type-coverage', title: 'type coverage', run: forScripts(typeCoverage) },
  {
    id: 'knip',
    title: 'dead code and unused dependencies',
    run: forScripts((member: Member): GateResult => knip(member)),
  },
  { id: 'generated', title: 'generated files', run: generated },
  { id: 'tests', title: 'suite and coverage', run: tests },
  { id: 'install-scripts', title: 'install-script decisions', run: installScripts },
  { id: 'release-age', title: 'release-age floor', run: releaseAge },
  { id: 'npm-inventory', title: 'npm dependency evidence', run: npmInventory },
  { id: 'browser-image', title: 'pinned browser image', run: browserImage },
  { id: 'npm-sbom', title: 'npm software bill of materials', run: npmSbom },
  { id: 'build', title: 'production build', run: build },
  { id: 'bundle', title: 'client bundle budget', run: bundle },
  { id: 'e2e', title: 'end-to-end suite', run: endToEnd },
  { id: 'image', title: 'deployable image', run: image },
]

/**
 * Look up one gate by identifier.
 * @param id the gate id.
 * @returns the gate, or undefined when this package ships none by that id.
 */
export const gateById = (id: string): Gate | undefined => GATES.find((gate: Gate): boolean => gate.id === id)
