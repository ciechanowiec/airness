// The language source rules, applied to every TypeScript file under the member's source roots that no generator
// writes: a generated artefact, the project's or a stack layer's, is the generator's to shape, as the lint,
// format and coverage gates already treat it.
import { existsSync, readFileSync } from 'node:fs'
import path from 'node:path'
import { hasExtension, isWithinSourceRoots, TYPESCRIPT_SOURCE_EXTENSIONS } from '#src/file-roles'
import { failed, type GateResult, passed } from '#src/gate-result'
import type { Member } from '#src/project'
import { matchesAnyGlob, memberFiles } from '#src/source-selection'
import { workingTreeFiles } from '#src/working-tree'
import {
  type CopiedFunction,
  type FunctionPlace,
  findCopiedFunctions,
  type SourceFileText,
} from './copied-functions.js'
import { findSourceViolations } from './source-rules.js'
import type { SourceViolation } from './source-violation.js'

const candidatesOf = (member: Member): readonly string[] =>
  memberFiles(workingTreeFiles(member.root), member.siblingPaths).filter(
    (file: string): boolean =>
      hasExtension(file, TYPESCRIPT_SOURCE_EXTENSIONS) &&
      isWithinSourceRoots(file, member.settings.sourceRoots) &&
      !matchesAnyGlob(file, member.settings.generatedArtefacts) &&
      existsSync(path.join(member.root, file)),
  )

const placeOf = ({ file, line }: FunctionPlace): string => `${file}:${String(line)}`

const copiesIn = (sources: readonly SourceFileText[]): readonly string[] =>
  findCopiedFunctions(sources).map(({ name, places }: CopiedFunction): string => {
    const [first = '', ...others]: readonly string[] = places.map((place: FunctionPlace): string => placeOf(place))
    return (
      `${first} [copied-function] ${name} is written out alike in ${String(places.length)} files; ` +
      `export it from one module and import it there, also in ${others.join(', ')}`
    )
  })

/** Apply the source rules to every TypeScript file under the declared source roots but the generated ones. */
export const sourceRules = (member: Member): GateResult => {
  const sources: readonly SourceFileText[] = candidatesOf(member).map(
    (file: string): SourceFileText => ({ file, text: readFileSync(path.join(member.root, file), 'utf8') }),
  )
  const violations: readonly string[] = sources.flatMap(({ file, text }: SourceFileText): readonly string[] =>
    findSourceViolations(text, file).map(
      (violation: SourceViolation): string =>
        `${file}:${String(violation.line)} [${violation.rule}] ${violation.reason}`,
    ),
  )
  const findings: readonly string[] = [...violations, ...copiesIn(sources)]
  return findings.length > 0
    ? failed(`${String(findings.length)} source rule violation(s)`, findings)
    : passed(`${String(sources.length)} source file(s) follow the source rules`)
}
