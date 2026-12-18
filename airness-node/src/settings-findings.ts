// The findings a node project's declared settings earn on their own: a level that names neither level, a retired
// key, and an exclusion that states no role, names no runtime, or reaches no file. Reading the settings into their
// defaults is settings.ts; judging what was declared is here, so each gate that reports a declaration reads it
// from one place.

import { CONTRAST_SETTING, FOCUS_OBSCURED_SETTING, TARGET_SIZE_SETTING } from './accessibility-levels.js'
import { hasExtension, JAVASCRIPT_EXTENSIONS, matchesGlob, matchesRole } from './file-roles.js'
import { isJavascriptRuntime, JAVASCRIPT_RUNTIMES } from './javascript-runtimes.js'
import { readKey } from './json-shapes.js'
import {
  type DeclaredExclusion,
  JAVASCRIPT_SETTING,
  PRODUCTION_ENTRIES_SETTING,
  SETTINGS_KEY,
  settingsBlock,
  withoutTrailingSlash,
} from './settings.js'

const LEVELS: ReadonlySet<unknown> = new Set(['AA', 'AAA'])

const LEVEL_SETTINGS: readonly string[] = [TARGET_SIZE_SETTING, CONTRAST_SETTING, FOCUS_OBSCURED_SETTING]

/**
 * Why a level setting reads as nothing it can mean, so a mistyped "AAA" is not taken for the AA it falls back to.
 * @param manifest the member's package.json.
 * @returns one sentence per setting that names neither level.
 */
export const accessibilityLevelFindings = (manifest: unknown): readonly string[] =>
  LEVEL_SETTINGS.flatMap((setting: string): readonly string[] => {
    const value: unknown = readKey(readKey(manifest, SETTINGS_KEY), setting)
    return value === undefined || LEVELS.has(value)
      ? []
      : [`airness.${setting} is ${JSON.stringify(value)}; name "AA", the default, or "AAA"`]
  })

// Settings the harness once read and no longer does, each with why. Any other key the block does not know is passed
// over, but a project that still declares one of these believes it changes a gate, so it is told to delete it.
const RETIRED_SETTINGS: ReadonlyMap<string, string> = new Map([
  ['productionDeadCode', 'the production run of the knip gate always happens, so the key changes nothing'],
])

/**
 * Report every retired setting the project still declares.
 * @param packageJson the parsed package.json of the node project.
 * @returns one finding per retired key, naming why it is retired and the repair.
 */
export const retiredSettings = (packageJson: unknown): readonly string[] => {
  const declared: Record<string, unknown> = settingsBlock(packageJson)
  return [...RETIRED_SETTINGS]
    .filter(([key]: readonly [string, string]): boolean => Object.hasOwn(declared, key))
    .map(
      ([key, reason]: readonly [string, string]): string => `package.json ${SETTINGS_KEY}.${key}: ${reason}; delete it`,
    )
}

/**
 * Report every declared exclusion the harness cannot honour because it states no role.
 * @param entries the exclusions the project declared.
 * @returns one message per entry that states no reason.
 */
export const findConvenienceExclusions = (entries: readonly DeclaredExclusion[]): readonly string[] =>
  entries.flatMap((entry: DeclaredExclusion): readonly string[] =>
    entry.reason.length === 0
      ? [
          `${entry.setting} entry "${entry.pattern}" states no reason; ` +
            'an exclusion is granted by file role, so the role must be written down',
        ]
      : [],
  )

/**
 * Report every allowlist entry that names no engine its file runs in, or one the harness does not lint for.
 * @param entries the exclusions the project declared.
 * @returns one message per entry, listing the runtimes it may declare.
 */
export const findUndeclaredRuntimes = (entries: readonly DeclaredExclusion[]): readonly string[] =>
  entries
    .filter(
      (entry: DeclaredExclusion): boolean =>
        entry.setting === JAVASCRIPT_SETTING && !isJavascriptRuntime(entry.runtime),
    )
    .map(
      (entry: DeclaredExclusion): string =>
        `${entry.setting} entry "${entry.pattern}" ` +
        (entry.runtime === undefined || entry.runtime.length === 0
          ? 'declares no runtime'
          : `declares unknown runtime "${entry.runtime}"`) +
        `; declare the engine its file runs in, one of: ${JAVASCRIPT_RUNTIMES.join(', ')}`,
    )

const reachesCandidate = (entry: DeclaredExclusion, candidate: string): boolean => {
  if (entry.kind === 'glob') {
    return matchesGlob(entry.pattern, candidate)
  }
  if (entry.kind === 'directory') {
    return candidate.startsWith(`${withoutTrailingSlash(entry.pattern)}/`)
  }
  return matchesRole(candidate, [entry.pattern])
}

// A route prefix names a URL the running application serves, which no file in the tree can show, so its
// reach is not judged here.
const reachesAny = (entry: DeclaredExclusion, candidates: readonly string[]): boolean =>
  entry.kind === 'route' || candidates.some((candidate: string): boolean => reachesCandidate(entry, candidate))

/**
 * Report every declared exclusion that matches none of the paths it could have excluded.
 *
 * An exclusion that reaches nothing leaves the report reading exactly as it would have read without it,
 * so it records a decision nobody can see the effect of, and it outlives the file it was written for.
 * @param entries the exclusions the project declared.
 * @param candidates the paths the corresponding gate would otherwise have judged.
 * @returns one message per entry that reaches nothing.
 */
export const findUnreachedExclusions = (
  entries: readonly DeclaredExclusion[],
  candidates: readonly string[],
): readonly string[] =>
  entries
    .filter((entry: DeclaredExclusion): boolean => entry.pattern.length > 0 && entry.reason.length > 0)
    .filter((entry: DeclaredExclusion): boolean => !reachesAny(entry, candidates))
    .map((entry: DeclaredExclusion): string =>
      entry.setting === PRODUCTION_ENTRIES_SETTING
        ? `${entry.setting} entry "${entry.pattern}" names no file; ` +
          'an entry point that matches nothing records a decision with no effect'
        : `${entry.setting} entry "${entry.pattern}" excludes nothing; ` +
          'it matches no file the gate would have judged, so it records a decision with no effect',
    )

// Which paths an exclusion has to reach is decided by the SETTING it came from, never by how its pattern
// is written: a JavaScript allowlist entry is judged against the JavaScript files alone.
const candidatesFor = (setting: string, tracked: readonly string[]): readonly string[] =>
  setting === JAVASCRIPT_SETTING
    ? tracked.filter((file: string): boolean => hasExtension(file, JAVASCRIPT_EXTENSIONS))
    : tracked

/**
 * Report every declared exclusion that reaches none of the paths ITS OWN setting could have excluded.
 * @param entries the exclusions the project declared, across every setting.
 * @param tracked the member-relative paths of the files a commit would carry.
 * @returns one message per entry that reaches nothing.
 */
export const findUnreachedExclusionsBySetting = (
  entries: readonly DeclaredExclusion[],
  tracked: readonly string[],
): readonly string[] =>
  [...new Set<string>(entries.map((entry: DeclaredExclusion): string => entry.setting))].flatMap(
    (setting: string): readonly string[] =>
      findUnreachedExclusions(
        entries.filter((entry: DeclaredExclusion): boolean => entry.setting === setting),
        candidatesFor(setting, tracked),
      ),
  )
