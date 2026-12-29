// The TypeScript sources of a Payload member that the Payload source rules read: every file under its source
// roots that a commit would carry, without the files a generator owns or another member's files.
import { existsSync, readFileSync } from 'node:fs'
import path from 'node:path'
import type { SpecSource } from '@airness/node/axe-coverage'
import { isWithinSourceRoots, SCRIPT_EXTENSIONS, TYPESCRIPT_SOURCE_EXTENSIONS } from '@airness/node/file-roles'
import { matchesAnyGlob, memberFiles } from '@airness/node/source-selection'
import { workingTreeFiles } from '@airness/node/working-tree'
import type { PayloadMember } from './payload-member.js'

const isTypeScript = (file: string): boolean =>
  TYPESCRIPT_SOURCE_EXTENSIONS.some((extension: string): boolean => file.endsWith(extension))

/**
 * Every script of the member, generated ones included, which the endpoint access rules read, because a route under
 * a generated directory answers to a stranger as any other does.
 * @param target the member.
 * @returns the scripts, by path relative to the member.
 */
export const endpointSourcesOf = (target: PayloadMember): readonly SpecSource[] => {
  const { root, settings, siblingPaths } = target.member
  return memberFiles(workingTreeFiles(root), siblingPaths)
    .filter(
      (file: string): boolean =>
        SCRIPT_EXTENSIONS.some((extension: string): boolean => file.endsWith(extension)) &&
        isWithinSourceRoots(file, settings.sourceRoots) &&
        existsSync(path.join(root, file)),
    )
    .map((file: string): SpecSource => ({ path: file, source: readFileSync(path.join(root, file), 'utf8') }))
}

/**
 * The member's TypeScript sources the Payload rules read, each with its text.
 * @param target the member.
 * @returns the sources, by path relative to the member.
 */
export const payloadSourcesOf = (target: PayloadMember): readonly SpecSource[] =>
  endpointSourcesOf(target).filter(
    (file: SpecSource): boolean =>
      isTypeScript(file.path) && !matchesAnyGlob(file.path, target.member.settings.generatedArtefacts),
  )
