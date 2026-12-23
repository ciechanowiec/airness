// The Tailwind facet: every visual value a Tailwind project renders comes from the theme. The rule lives in
// tailwind-tokens.ts; this file supplies which files carry Tailwind classes and what a finding reads like.
import { readFileSync } from 'node:fs'
import path from 'node:path'
import { isTailwindProject } from '#src/facets'
import { hasExtension, isWithinSourceRoots, STYLESHEET_EXTENSIONS } from '#src/file-roles'
import { failed, type GateResult, notApplicable, passed } from '#src/gate-result'
import type { Member } from '#src/project'
import { matchesAnyGlob, memberFiles } from '#src/source-selection'
import { presentWorkingTreeFiles } from '#src/working-tree'
import { type ArbitraryValueViolation, findArbitraryValues, findWholeTransitions } from './tailwind-tokens.js'

// Scoped by role rather than by a list of folders. A Tailwind class is written in markup: JSX in a client-rendered
// project, and an HTML template, such as a Thymeleaf page, in a server-rendered one whose Tailwind build reads
// its templates. Those are where the rule can find a class, and markup alone is also the scope that keeps the
// rule from misreading a regex character class such as `[a-z]-[0-9]` in ordinary TypeScript.
const MARKUP_EXTENSIONS: readonly string[] = ['.tsx', '.jsx', '.html', '.htm']

const isScanned = (member: Member, file: string, extensions: readonly string[]): boolean =>
  hasExtension(file, extensions) &&
  isWithinSourceRoots(file, member.settings.sourceRoots) &&
  !matchesAnyGlob(file, member.settings.generatedArtefacts)

const findingsIn = (
  member: Member,
  files: readonly string[],
  find: (content: string) => readonly ArbitraryValueViolation[],
  messageOf: (value: string) => string,
): readonly string[] =>
  files.flatMap((file: string): readonly string[] =>
    find(readFileSync(path.join(member.root, file), 'utf8')).map(
      (violation: ArbitraryValueViolation): string =>
        `${file}:${String(violation.line)}:${String(violation.column)} ${messageOf(violation.value)}`,
    ),
  )

const arbitraryMessage = (value: string): string =>
  `arbitrary Tailwind value \`${value}\`; apply a theme token through a utility class`

const transitionMessage = (value: string): string =>
  `\`${value}\` animates every property; name the ones that change, as \`transition-colors\` or ` +
  '`transition-[opacity,scale]` does'

/**
 * Every visual value in a Tailwind project's markup comes from the theme rather than an arbitrary literal, and no
 * class, in markup or applied in a stylesheet, animates every property.
 */
export const tailwindTokens = (member: Member): GateResult => {
  if (!isTailwindProject(member)) {
    return notApplicable('the member does not declare tailwindcss')
  }
  const files: readonly string[] = memberFiles(presentWorkingTreeFiles(member.root), member.siblingPaths)
  const markup: readonly string[] = files.filter((file: string): boolean => isScanned(member, file, MARKUP_EXTENSIONS))
  const stylesheets: readonly string[] = files.filter((file: string): boolean =>
    isScanned(member, file, STYLESHEET_EXTENSIONS),
  )
  const arbitrary: readonly string[] = findingsIn(member, markup, findArbitraryValues, arbitraryMessage)
  const transitions: readonly string[] = [
    ...findingsIn(
      member,
      markup,
      (content: string): readonly ArbitraryValueViolation[] => findWholeTransitions(content, false),
      transitionMessage,
    ),
    ...findingsIn(
      member,
      stylesheets,
      (content: string): readonly ArbitraryValueViolation[] => findWholeTransitions(content, true),
      transitionMessage,
    ),
  ]
  return arbitrary.length + transitions.length > 0
    ? failed(
        `${String(arbitrary.length)} arbitrary Tailwind value(s), ${String(transitions.length)} transition(s) of every property`,
        [...arbitrary, ...transitions],
      )
    : passed(`${String(markup.length)} markup file(s) use only token-bound Tailwind utilities`)
}
