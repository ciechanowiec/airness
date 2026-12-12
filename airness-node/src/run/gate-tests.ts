// The member's own suite, run by the member's own Vitest under the shipped configuration, with the per-file
// coverage floor. The runner is the member's copy because its specs import it, and a second copy would load
// a second module registry.
import path from 'node:path'
import { clockedEnvironment } from '#src/browser/clock-environment'
import { fromRun } from '#src/exec'
import { isBrowserApp } from '#src/facets'
import { matchesGlob } from '#src/file-roles'
import { failed, type GateResult, passed } from '#src/gate-result'
import { isHarnessPackage, SHIPPED_SPEC_SOURCES } from '#src/harness-packages'
import { asRecord, asText } from '#src/json-shapes'
import { harnessDirectory, type Member } from '#src/project'
import { matchesAnyGlob, memberFiles } from '#src/source-selection'
import { misplacedSpecs } from '#src/spec-roles'
import { coverageCandidates } from '#src/vitest/coverage-policy'
import { testTimeZoneEnvironment } from '#src/vitest/test-time-zone'
import { presentWorkingTreeFiles } from '#src/working-tree'
import { runApp } from './app-process.js'
import { isolatedGitEnvironment } from './git-isolation.js'
import { memberBin } from './member-tools.js'
import { withPretest } from './test-invocation.js'

const VITEST: string = 'vitest'

// A harness package ships end-to-end specs from its sources, which the e2e gate runs from the built package in
// every browser application rather than in the package itself.
const isShippedSpec = (member: Member, file: string): boolean =>
  isHarnessPackage(asText(asRecord(member.packageJson)['name'])) && matchesGlob(SHIPPED_SPEC_SOURCES, file)

// The member's own suite under the shipped configuration.
const suite = (member: Member): GateResult => {
  if (
    coverageCandidates(presentWorkingTreeFiles(member.root), member.settings, member.siblingPaths, member.hasOwnRuntime)
      .length === 0
  ) {
    return passed('the member holds no source the floor measures, so there is no suite to run')
  }
  const vitest: string | undefined = memberBin(member, VITEST)
  if (vitest === undefined) {
    return failed('vitest could not be resolved from the member', [
      'declare vitest and @vitest/coverage-v8 as development dependencies; the member runs its own copy',
    ])
  }
  const config: string = path.join(harnessDirectory(), 'dist', 'vitest', 'vitest.js')
  return withPretest(member, () =>
    fromRun(
      runApp(member, [vitest, 'run', '--config', config, '--coverage'], {
        cwd: member.root,
        // The whole run, its global setup included, reads the managed Git configuration rather than the machine's,
        // and runs in the test zone rather than the machine's.
        env: {
          ...clockedEnvironment(member, '--no-deprecation'),
          ...isolatedGitEnvironment(member.root),
          ...testTimeZoneEnvironment(),
        },
      }),
      'the suite passes and every measured file meets the coverage floor',
      'the suite failed, or a file is below the coverage floor',
    ),
  )
}

/** Every spec sits where a runner collects it, the suite passes, and every measured file meets the floor. */
export const tests = (member: Member): GateResult => {
  const files: readonly string[] = memberFiles(presentWorkingTreeFiles(member.root), member.siblingPaths).filter(
    (file: string): boolean => !matchesAnyGlob(file, member.settings.generatedArtefacts),
  )
  const misplaced: readonly string[] = misplacedSpecs(
    files.filter((file: string): boolean => !isShippedSpec(member, file)),
    isBrowserApp(member),
  )
  if (misplaced.length > 0) {
    return failed(`${String(misplaced.length)} spec file(s) no runner collects`, misplaced)
  }
  return suite(member)
}
