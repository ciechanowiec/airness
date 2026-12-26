// The types Next.js generates from a member's routes: `.next/types` and the `next-env.d.ts` that imports them. Until
// they exist, a module such as `next/root-params` is untyped and everything imported from it is `any`, so the gates
// that read types would judge a fresh checkout differently from a machine that has built before.
import { fromRun } from '#src/exec'
import { isNextApp } from '#src/facets'
import type { GateResult } from '#src/gate-result'
import type { Member } from '#src/project'
import { runApp } from './app-process.js'
import { memberBin } from './member-tools.js'
import { nextEnvironment, UNRESOLVED_NEXT } from './next-build.js'
import { withPretest } from './test-invocation.js'

/**
 * Generate the types of a Next.js application with the member's own `next`, run as the build gate runs `next build`,
 * after the declared preparation and under the declared wrapper: Next.js calls the `redirects()` and `rewrites()` of
 * the configuration, which may read a service those start.
 * @param member the member.
 * @returns the failure, or undefined when the types are generated or the member is no Next.js application.
 */
export const nextTypesFailure = (member: Member): GateResult | undefined => {
  if (!isNextApp(member)) {
    return undefined
  }
  const next: string | undefined = memberBin(member, 'next')
  if (next === undefined) {
    return UNRESOLVED_NEXT
  }
  const generated: GateResult = withPretest(
    member,
    (): GateResult =>
      fromRun(
        runApp(member, [next, 'typegen'], { cwd: member.root, env: nextEnvironment(member) }),
        'Next.js generated its types',
        'Next.js could not generate its types',
      ),
  )
  return generated.ok ? undefined : generated
}
