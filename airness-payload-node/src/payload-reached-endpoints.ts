// The access decision a route handler, server action or rendered page leaves to the default in a function it calls
// or renders. The endpoint scopes and the reading of a call are payload-policy's, so both rules judge one call alike.

import type { SpecSource } from '@airness/node/axe-coverage'
import { lineOf, stripComments } from '@airness/node/source-text'
import { escapeForRegex } from '@airness/node/text-escapes'
import {
  ENDPOINT_CONSEQUENCE,
  ENDPOINT_RULE,
  type EndpointScope,
  endpointScopesIn,
  isEndpointModule,
  payloadReceiverIn,
  prologueOf,
  unstatedAccessIn,
} from './payload-policy.js'
import type { PayloadViolation } from './payload-source.js'
import type { LocatedViolation } from './relationship-cleanup.js'
import { type ReachedFunction, reachedFunctions } from './source-reach.js'

// Where a scope first calls or renders a name, so the finding points at the line that reaches the helper.
const callSiteOf = (code: string, scope: EndpointScope, name: string): number => {
  const escaped: string = escapeForRegex(name)
  const call: RegExp = new RegExp(String.raw`(?<![\w$.])${escaped}\s*\(|<${escaped}(?![\w$])`, 'u')
  const found: number = code.slice(scope.start, scope.end).search(call)
  return scope.start + Math.max(found, 0)
}

// A function outside every module the rule judges whole answers through its caller. One inside such a module is
// left to that module's own finding, which reports it once.
const isJudgedThroughItsCaller = (reached: ReachedFunction): boolean => !isEndpointModule(reached.path, reached.module)

// A module whose directive prologue says `'use client'` runs in the browser, where no Local API call can.
const opensWithClientDirective = (code: string): boolean => prologueOf(code).includes('use client')

// A function named as a component is one, and a server component renders for the same visitor as the page.
const COMPONENT_NAME: RegExp = /^[A-Z]/u

const isServerComponent = (reached: ReachedFunction): boolean =>
  COMPONENT_NAME.test(reached.name) && !opensWithClientDirective(reached.module)

// The functions the scope reaches whose calls answer to the stranger: each one the scope calls or renders, and,
// through a server component it renders, each one that component calls in turn, as `src/queries` holds the reads
// of a page's components. A function the rule judges whole in its own module is left to that module.
const reachedFromScope = (
  code: string,
  scope: EndpointScope,
  filePath: string,
  files: readonly SpecSource[],
): readonly (readonly [ReachedFunction, string])[] => {
  const direct: readonly ReachedFunction[] = reachedFunctions(
    code,
    code.slice(scope.start, scope.end),
    filePath,
    files,
  ).filter((reached: ReachedFunction): boolean => isJudgedThroughItsCaller(reached))
  return direct.flatMap((reached: ReachedFunction): readonly (readonly [ReachedFunction, string])[] => [
    [reached, reached.name],
    ...(isServerComponent(reached)
      ? reachedFunctions(reached.module, reached.body, reached.path, files)
          .filter((inner: ReachedFunction): boolean => isJudgedThroughItsCaller(inner))
          .filter((inner: ReachedFunction): boolean => inner.path !== reached.path || inner.name !== reached.name)
          .map((inner: ReachedFunction): readonly [ReachedFunction, string] => [inner, reached.name])
      : []),
  ])
}

const reachedAccessViolations = (
  code: string,
  scope: EndpointScope,
  reached: ReachedFunction,
  through: string,
): readonly PayloadViolation[] =>
  [
    ...new Set(
      unstatedAccessIn(reached.body, payloadReceiverIn(reached.module)).map(
        ([call]: readonly [string, number]): string => call.slice(1, -1),
      ),
    ),
  ].map(
    (operation: string): PayloadViolation => ({
      line: lineOf(code, callSiteOf(code, scope, through)),
      rule: ENDPOINT_RULE,
      reason:
        `state overrideAccess: false on ${operation}() in ${reached.name}(), which ` +
        (through === reached.name
          ? 'this route handler, server action or page calls'
          : `the server component ${through}, which this page renders, calls`) +
        ` from "${reached.specifier}"; ${ENDPOINT_CONSEQUENCE}`,
    }),
  )

/**
 * The access decision a route handler, server action or rendered page leaves to the default in a function
 * it calls or renders.
 *
 * A handler that hands its read to a helper in `src/lib` runs that read on behalf of the same stranger, so
 * the helper's call answers to the rule exactly as one written in the handler would. The call is followed
 * once, into the member's own source, as `source-reach.ts` explains. A server component the page renders runs
 * for the same visitor and is where the App Router fetches data, so its own calls are followed once more. A
 * function in a module the rule already judges whole is left to that module's own finding.
 * @param files every source file of the member, as read.
 * @returns one violation per operation a reached function leaves to the default, located on the line of
 *   the handler that calls or renders it.
 */
export const findReachedEndpointViolations = (files: readonly SpecSource[]): readonly LocatedViolation[] =>
  files.flatMap((file: SpecSource): readonly LocatedViolation[] => {
    const code: string = stripComments(file.source)
    return endpointScopesIn(file.path, code)
      .flatMap((scope: EndpointScope): readonly PayloadViolation[] =>
        reachedFromScope(code, scope, file.path, files).flatMap(
          ([reached, through]: readonly [ReachedFunction, string]): readonly PayloadViolation[] =>
            reachedAccessViolations(code, scope, reached, through),
        ),
      )
      .map((violation: PayloadViolation): LocatedViolation => ({ path: file.path, violation }))
  })
