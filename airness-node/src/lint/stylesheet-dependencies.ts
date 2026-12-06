// A production stylesheet that imports a package ships what the package holds: the stylesheet build inlines its rules,
// and the fonts and images they point at are copied beside the output. The package is therefore part of the product,
// and the third-party notices name only the packages a member depends on in production, so a production stylesheet
// never imports a development-only dependency. The import graph the architecture analyzer reads is the scripts'
// alone, so the stylesheets are read here.
import { hasExtension, isWithinSourceRoots, productionSourceRoots, STYLESHEET_EXTENSIONS } from '#src/file-roles'
import { asRecord } from '#src/json-shapes'
import { matchesAnyGlob } from '#src/source-selection'

/** What a member declares and holds that the rule reads. */
export interface StylesheetMember {
  /** The member's files, relative to its directory. */
  readonly files: readonly string[]
  /** Reads one of those files. */
  readonly read: (file: string) => string
  /** The member's parsed package.json. */
  readonly manifest: unknown
  readonly sourceRoots: readonly string[]
  readonly generatedArtefacts: readonly string[]
}

const BLOCK_COMMENT: RegExp = /\/\*[\s\S]*?\*\//gu

// CSS `@import`, Tailwind's `@plugin` and `@reference`, and Sass's `@use` and `@forward`.
const RULES: string = 'import|plugin|reference|use|forward'

// A loading rule naming what it loads as a quoted string, inside `url()` or not.
const QUOTED: RegExp = new RegExp(
  String.raw`@(?<rule>${RULES})\s+(?:url\(\s*)?(?<quote>["'])(?<specifier>.+?)\k<quote>`,
  'gu',
)

// A loading rule naming what it loads as the bare argument of `url()`.
const BARE: RegExp = new RegExp(String.raw`@(?<rule>${RULES})\s+url\(\s*(?<specifier>[^\s"')]+)\s*\)`, 'gu')

// What a bundler strips before it resolves a package: Sass's `pkg:` scheme and webpack's `~`.
const PACKAGE_PREFIX: RegExp = /^(?:pkg:|~)/u

// A relative or absolute path, a fragment, or any other scheme, such as `https:`, `data:` or Sass's `sass:`.
const NOT_A_PACKAGE: RegExp = /^(?:[./#]|[a-z][a-z0-9+.-]*:)/iu

const SCOPE_PREFIX: string = '@'

// A scoped package is named by its scope and the name within it.
const SCOPED_SEGMENTS: number = 2

const PRODUCTION_BLOCKS: readonly string[] = ['dependencies', 'optionalDependencies', 'peerDependencies']

/** One package a stylesheet loads, with the rule and the specifier that load it. */
interface LoadedPackage {
  readonly rule: string
  readonly specifier: string
  readonly name: string
}

const packageNameOf = (specifier: string): string | undefined => {
  const bare: string = specifier.replace(PACKAGE_PREFIX, '')
  if (bare.length === 0 || NOT_A_PACKAGE.test(bare)) {
    return undefined
  }
  const segments: readonly string[] = bare.split('/')
  const name: string = segments.slice(0, bare.startsWith(SCOPE_PREFIX) ? SCOPED_SEGMENTS : 1).join('/')
  return name.length > 0 ? name : undefined
}

const loadedPackages = (text: string): readonly LoadedPackage[] => {
  const uncommented: string = text.replaceAll(BLOCK_COMMENT, '')
  return [...uncommented.matchAll(QUOTED), ...uncommented.matchAll(BARE)].flatMap(
    (match: RegExpExecArray): readonly LoadedPackage[] => {
      const specifier: string = match.groups?.['specifier'] ?? ''
      const name: string | undefined = packageNameOf(specifier)
      return name === undefined ? [] : [{ rule: match.groups?.['rule'] ?? '', specifier, name }]
    },
  )
}

const isDevelopmentOnly = (manifest: unknown, name: string): boolean =>
  Object.hasOwn(asRecord(asRecord(manifest)['devDependencies']), name) &&
  !PRODUCTION_BLOCKS.some((block: string): boolean => Object.hasOwn(asRecord(asRecord(manifest)[block]), name))

const isProductionStylesheet = (member: StylesheetMember, file: string): boolean =>
  hasExtension(file, STYLESHEET_EXTENSIONS) &&
  isWithinSourceRoots(file, productionSourceRoots(member.sourceRoots)) &&
  !matchesAnyGlob(file, member.generatedArtefacts)

/**
 * Every package a production stylesheet of the member loads while the member depends on it only in development.
 * @param member the member's files, manifest and settings.
 * @returns one finding per loading rule, stylesheet by stylesheet.
 */
export const developmentStylesheetImports = (member: StylesheetMember): readonly string[] =>
  member.files
    .filter((file: string): boolean => isProductionStylesheet(member, file))
    .flatMap((file: string): readonly string[] =>
      loadedPackages(member.read(file))
        .filter((loaded: LoadedPackage): boolean => isDevelopmentOnly(member.manifest, loaded.name))
        .map(
          (loaded: LoadedPackage): string =>
            `${file}: @${loaded.rule} "${loaded.specifier}" ships ${loaded.name}, a development-only dependency; ` +
            `move it to dependencies, so the third-party notices name it`,
        ),
    )
