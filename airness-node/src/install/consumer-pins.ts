// The versions the harness decides for libraries a member may leave out, but whose behaviour a gate is written
// against once the member declares them. The harness imports none of them, so it cannot pin them by declaring
// a dependency, and declaring one would install Storybook or a framework into every project that has none.
// This module is that source instead, and the wiring gate holds what a member's lockfile resolves to it.
import { asText, readKey } from '#src/json-shapes'

/** The Storybook release the browser sweep reads stories from, through its index and its preview. */
export const STORYBOOK_VERSION: string = '11.0.2'

/** The package that carries Storybook's own version, and every package of its repository with it. */
const STORYBOOK: string = 'storybook'

/** The scope Storybook publishes its own packages under, beside the community packages it hosts there. */
const STORYBOOK_SCOPE: string = '@storybook/'

// The Storybook repository, however a manifest spells its address: a URL with or without `.git` or `git+`,
// a `github:` shorthand, or the bare `owner/name` npm accepts. Another repository under the same owner, such as
// storybookjs/test-runner, releases at versions of its own.
const STORYBOOK_REPOSITORY: RegExp = /(?:^|[/:])storybookjs\/storybook(?:\.git)?\/?$/iu

/** The Tailwind CSS major the shipped Stylelint and Biome configurations and the tokens gate are written for. */
const TAILWIND_MAJOR: number = 4

/** The harness's own dependency whose major names the Next.js major its lint rules are written for. */
const NEXT_RULES: string = '@next/eslint-plugin-next'

/** A library the harness holds to one major, and what of the harness is written for that major. */
export interface MajorPin {
  readonly major: number
  readonly what: string
}

/**
 * The major of a resolved version.
 * @param version a version such as `16.4.6` or `17.0.0-canary.3`.
 * @returns its leading number, or undefined for anything else, such as an alias or a protocol.
 */
export const majorOf = (version: string): number | undefined => {
  const major: string | undefined = /^(\d+)\./u.exec(version)?.[1]
  return major === undefined ? undefined : Number(major)
}

/**
 * The libraries the harness holds to one major, each only once a member declares it.
 * @param pins the versions the harness's own manifest depends on.
 * @returns each library's major, by name.
 */
export const majorPins = (pins: Readonly<Record<string, string>>): ReadonlyMap<string, MajorPin> => {
  const next: number | undefined = majorOf(pins[NEXT_RULES] ?? '')
  return new Map<string, MajorPin>([
    ...(next === undefined ? [] : [['next', { major: next, what: 'Next.js rules' }] as const]),
    ['tailwindcss', { major: TAILWIND_MAJOR, what: 'Stylelint, Biome and Tailwind token rules' }],
  ])
}

/**
 * Whether a package is released with Storybook itself, and so at Storybook's version.
 * @param name the package name a member declares.
 * @param manifest the package.json the member installed for it, or undefined when it is not installed.
 * @returns true for Storybook and for every package of its repository; a package of the scope that is not
 * installed counts as one, since nothing shows it comes from elsewhere.
 */
export const isStorybookPackage = (name: string, manifest: unknown): boolean => {
  if (name === STORYBOOK) {
    return true
  }
  if (!name.startsWith(STORYBOOK_SCOPE)) {
    return false
  }
  if (manifest === undefined) {
    return true
  }
  const repository: unknown = readKey(manifest, 'repository')
  const address: string = typeof repository === 'string' ? repository : asText(readKey(repository, 'url'))
  return STORYBOOK_REPOSITORY.test(address)
}
