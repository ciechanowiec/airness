// A tool the member itself declares, resolved the way the member's own code resolves it. A framework's
// command line, such as `next`, has to be the member's copy: it builds and serves the member's code with the
// framework version the member locked.
import { existsSync } from 'node:fs'
import { createRequire } from 'node:module'
import path from 'node:path'
import { asRecord, asStringRecord, asText } from './json-shapes.js'
import { type Member, readJson } from './project.js'

// The manifest is looked up along the member's node_modules directories, as Node looks up the package itself,
// because resolving `<package>/package.json` passes through the package's exports map, and many a package
// exports no manifest there.
const manifestOf = (member: Member, packageName: string): string | undefined =>
  (createRequire(path.join(member.root, 'package.json')).resolve.paths(packageName) ?? [])
    .map((directory: string): string => path.join(directory, packageName, 'package.json'))
    .find((manifest: string): boolean => existsSync(manifest))

/**
 * The entry point of a command a package the member resolves ships.
 * @param member the member.
 * @param packageName the package, as the member declares it.
 * @param binName the command, when it differs from the package name.
 * @returns the absolute path of the command's script, or undefined when the member resolves no such package.
 */
export const memberBin = (member: Member, packageName: string, binName: string = packageName): string | undefined => {
  const manifest: string | undefined = manifestOf(member, packageName)
  if (manifest === undefined) {
    return undefined
  }
  try {
    const bin: unknown = asRecord(readJson(manifest))['bin']
    const script: string = typeof bin === 'string' ? bin : asText(asStringRecord(bin)[binName])
    return script.length > 0 ? path.join(path.dirname(manifest), script) : undefined
  } catch {
    return undefined
  }
}
