// The type-aware lint layer, under the shipped ESLint configuration rather than any file the project keeps:
// the node layer's, with the blocks a declared stack layer adds composed after it by the harness.
import path from 'node:path'
import { fromRun, runNode } from '#src/exec'
import type { GateResult } from '#src/gate-result'
import { harnessDirectory, type Member, resolveTool } from '#src/project'
import { ignoredWorkingTreePaths } from '#src/working-tree'
import { eslintArguments } from '#src/workspace'

/**
 * The shipped configuration, `eslint-layered`, which refuses, and so fails the gate, a stack layer block that
 * would weaken the node layer's verdict. The project names neither it nor the layer's blocks.
 * @returns the absolute path of the configuration.
 */
const shippedConfig = (): string => path.join(harnessDirectory(), 'dist', 'eslint', 'eslint-layered.js')

// Rules whose autofix changes what the code means rather than how it reads. `unicorn/prefer-https` rewrites an
// `http://` address to `https://`, which in a test that holds a plain-HTTP address on purpose inverts what the test
// asserts, and in code points it at another server. The formatter turns them off, so it never applies such a fix, and
// leaves the decision to a person.
const MEANING_CHANGING_FIXES: readonly string[] = ['unicorn/prefer-https']

const WRITE_ARGUMENTS: readonly string[] = [
  '--fix',
  ...MEANING_CHANGING_FIXES.flatMap((rule: string): readonly string[] => ['--rule', `${rule}: off`]),
]

/**
 * ESLint with the given configuration, over what a commit would carry: every path Git ignores, such as a static
 * site an auxiliary server built, is passed over. `--max-warnings=0` is the backstop behind the severity escalation in
 * `eslint-core.ts`: it fails the gate on a warning whatever its source.
 */
const eslintRun = (member: Member, mode: 'check' | 'write', config: string): GateResult => {
  const target: readonly string[] = eslintArguments(config, member.siblingPaths, ignoredWorkingTreePaths(member.root))
  return fromRun(
    runNode(resolveTool('eslint'), [...target, ...(mode === 'write' ? WRITE_ARGUMENTS : [])], { cwd: member.root }),
    'ESLint reports no defect',
    'ESLint reports at least one defect',
  )
}

/**
 * Judge the member with the harness-owned layered configuration.
 * @param member the member to judge.
 * @param config the configuration ESLint runs, the shipped one unless a caller names another.
 * @returns the verdict.
 */
export const eslint = (member: Member, config: string = shippedConfig()): GateResult =>
  eslintRun(member, 'check', config)

/** Apply fixable lint rules within the gate's own member and generated-file boundaries. */
export const eslintWrite = (member: Member): GateResult => eslintRun(member, 'write', shippedConfig())
