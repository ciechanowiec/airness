// Formatting is an explicit write operation. Its tools share the gates' selection and configuration.

import { hasScriptSources } from '#src/facets'
import { printFindings } from '#src/gate-invocation'
import type { GateResult } from '#src/gate-result'
import { biomeWrite } from '#src/lint/gate-biome'
import { cssWrite } from '#src/lint/gate-css'
import { eslintWrite } from '#src/lint/gate-eslint'
import { type Member, membersOf } from '#src/project'

// A failure is printed as its gate prints it, so the finding names the file, the line and the repair. What a tool
// printed on a pass is shown whole.
const report = (result: GateResult): void => {
  if (result.ok) {
    console.info(result.output ?? result.summary)
    return
  }
  console.info(result.summary)
  printFindings(result.findings)
}

const formatMember = (member: Member): number => {
  console.info(`Formatting ${member.path}`)
  // ESLint fixes can change formatting, so the second Biome pass settles their output. A member without a script
  // source of its own, such as a stylesheet-only tooling project beside a Java application, skips both, as the eslint
  // gate does: ESLint would fail on the tsconfig.json the member has no use for.
  const results: readonly GateResult[] = [
    biomeWrite(member),
    ...(hasScriptSources(member) ? [eslintWrite(member), biomeWrite(member)] : []),
    cssWrite(member),
  ]
  for (const result of results) {
    report(result)
  }
  return results.every((result: GateResult): boolean => result.ok) ? 0 : 1
}

/** Apply the shipped formatters to every member; full verification remains a separate Maven invocation. */
export const formatCommand = (directory: string): number => {
  const outcomes: readonly number[] = membersOf(directory).map((member: Member): number => formatMember(member))
  console.info('Formatting applied. Review the changes, then run mvn verify for the verification verdict.')
  return outcomes.every((code: number): boolean => code === 0) ? 0 : 1
}
