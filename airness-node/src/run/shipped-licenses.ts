// The third-party obligations of what a node project ships. The Java goal `airness:third-party-notices` writes, at
// prepare-package, the notices of every component the module ships and the list of those components into the module's
// build directory. The build gate carries the notices into a Next.js standalone output, and the image gate holds the
// final stage of every Dockerfile to copying that output, or the notices themselves, from the build context, so the
// image ships them: a stage that builds the application again inside the image runs no gate and carries none. LGPL lets
// a closed product ship a library only while the recipient can replace it, so every package licensed under LGPL alone
// must ship as its own unmodified package: present in the standalone output byte for byte as installed. A bundler that
// merged it into the build leaves no such package, and a project with no standalone output keeps none.
import { copyFileSync, type Dirent, existsSync, readdirSync, readFileSync, realpathSync } from 'node:fs'
import path from 'node:path'
import { asRecord, asText, isArray, isRecord } from '#src/json-shapes'
import { MANIFEST, readJson } from '#src/project'
import { finalStageCopies, type StageCopy } from './dockerfiles.js'

/** The notices file the Java goal writes and the standalone output carries at its root. */
const NOTICES_FILE: string = 'THIRD-PARTY-NOTICES.txt'
const PRODUCT_LICENSE_FILE: string = 'PRODUCT-LICENSE.txt'

const COMPONENTS_FILE: string = 'components.json'
const CONTRACT: number = 1
/** The directory a node project installs its packages in, which a package may nest one of its own in. */
export const NODE_MODULES: string = 'node_modules'
const PNPM_STORE: string = '.pnpm'
// Where airness:node-gate places a node project's results, beneath the module's build directory.
const RESULTS_SEGMENTS: readonly string[] = ['airness', 'node']
const MODULE_RESULTS: string = 'module'
const PROJECT_RESULTS: string = 'projects'
const MODULE_KEY: string = '.'

/** An npm package the module ships under LGPL alone. */
export interface LgplPackage {
  readonly name: string
  readonly version: string
}

/** Where the module's notices are, and which node project the gate runs in. */
export interface NoticesLocation {
  /** The `airness/notices` directory of the module's build directory. */
  readonly directory: string
  /** The node project's key, `.` for the module itself. */
  readonly projectKey: string
}

const isResultsAt = (parts: readonly string[], start: number): boolean =>
  RESULTS_SEGMENTS.every((segment: string, offset: number): boolean => parts[start + offset] === segment)

// The node project's key from the path below the results directory: `module`, or `projects/<key>`.
const projectKeyOf = (placement: readonly string[]): string | undefined => {
  const [kind, ...key] = placement
  if (kind === MODULE_RESULTS) {
    return key.length === 0 ? MODULE_KEY : undefined
  }
  return kind === PROJECT_RESULTS && key.length > 0 ? key.join('/') : undefined
}

const locationAt = (parts: readonly string[], start: number): NoticesLocation | undefined => {
  const projectKey: string | undefined = projectKeyOf(parts.slice(start + RESULTS_SEGMENTS.length))
  const build: string = parts.slice(0, start + 1).join(path.sep) || path.sep
  return projectKey === undefined ? undefined : { directory: path.join(build, 'notices'), projectKey }
}

/**
 * The notices directory of the module and the node project's key, from the directory airness:node-gate gave the
 * gate's result file: `<build>/airness/node/module` or `<build>/airness/node/projects/<key>`.
 * @param evidenceDirectory the directory of the gate's result file, undefined without `--result`.
 * @returns the location, or undefined when the gate runs outside airness:node-gate.
 */
export const noticesLocationOf = (evidenceDirectory: string | undefined): NoticesLocation | undefined => {
  if (evidenceDirectory === undefined) {
    return undefined
  }
  const parts: readonly string[] = path.resolve(evidenceDirectory).split(path.sep)
  return [...parts.keys()]
    .filter((start: number): boolean => isResultsAt(parts, start))
    .map((start: number): NoticesLocation | undefined => locationAt(parts, start))
    .findLast((location: NoticesLocation | undefined): boolean => location !== undefined)
}

/**
 * The npm packages of one node project the module ships under LGPL alone, from the components the Java goal listed.
 * @param location the module's notices and the node project's key.
 * @returns the packages, none when the module ships no third-party component, or the reason the list is unreadable.
 */
export const lgplPackagesOf = (location: NoticesLocation): readonly LgplPackage[] | { readonly problem: string } => {
  const file: string = path.join(location.directory, COMPONENTS_FILE)
  if (!existsSync(file)) {
    return []
  }
  const document: Record<string, unknown> = asRecord(readJson(file))
  const components: unknown = document['components']
  if (document['contract'] !== CONTRACT || !isArray(components) || !components.every(isRecord)) {
    return {
      problem: `${file} is not the contract ${String(CONTRACT)} component list airness:third-party-notices writes`,
    }
  }
  return components
    .filter(
      (component: Record<string, unknown>): boolean =>
        component['kind'] === 'npm' && component['lgplOnly'] === true && component['project'] === location.projectKey,
    )
    .map(
      (component: Record<string, unknown>): LgplPackage => ({
        name: asText(component['package']),
        version: asText(component['version']),
      }),
    )
}

/**
 * The directories the module's archive packs whole, such as its compiled output, from the components file.
 * @param location the module's notices.
 * @returns the directories, none when the module ships no third-party component or packs no output.
 */
export const packedOutputsOf = (location: NoticesLocation): readonly string[] => {
  const file: string = path.join(location.directory, COMPONENTS_FILE)
  const outputs: unknown = existsSync(file) ? asRecord(readJson(file))['outputs'] : undefined
  return isArray(outputs) ? outputs.map((output: unknown): string => asText(output)).filter(Boolean) : []
}

/**
 * Whether the module has notices to ship, which it has only when it ships a third-party component.
 * @param location the module's notices.
 * @returns true when the notices file exists.
 */
export const hasNotices = (location: NoticesLocation): boolean =>
  existsSync(path.join(location.directory, NOTICES_FILE))

/** The directory a Next.js build writes its standalone output to, whatever build directory holds it. */
export const STANDALONE_DIRECTORY: string = 'standalone'

const lastSegment = (source: string): string => source.slice(source.lastIndexOf('/') + 1)

// The files the repair copies are build output, so an image built from a working tree no build ran in finds none, and
// a build under -DskipTests that installs no node project writes them without the npm packages its inventory names.
const PREREQUISITE: string =
  "; the module's build writes those files at prepare-package, so build the image after that build, in the same " +
  'working tree, or hand a separate image build the notices it wrote, and not after a build under -DskipTests ' +
  'unless the module builds its frontend with airness:node-run, since such a build writes them without the npm ' +
  'packages'

/**
 * Why the image a Dockerfile builds would ship without the notices: its final stage copies from the build context
 * neither a standalone output, which the build gate carries the notices into, nor both notices files. A repair that
 * copies the notices files names the build that must precede the image build, since only that build writes them.
 * @param dockerfile the Dockerfile's path, as findings name it.
 * @param text the Dockerfile's text.
 * @param notices the notices directory relative to the build context with forward slashes, or undefined when it lies
 * outside the context.
 * @param standalone the standalone output relative to the build context, which the repair names when the notices lie
 * outside it.
 * @returns the finding, none when the image carries the notices.
 */
export const imageNoticesFindings = (
  dockerfile: string,
  text: string,
  notices: string | undefined,
  standalone: string,
): readonly string[] => {
  const copied: readonly string[] = finalStageCopies(text)
    .filter((copy: StageCopy): boolean => copy.fromContext)
    .flatMap((copy: StageCopy): readonly string[] => copy.sources)
  const files: readonly string[] = [NOTICES_FILE, PRODUCT_LICENSE_FILE]
  const carriesNotices: boolean =
    notices !== undefined &&
    (copied.includes(notices) || files.every((file: string): boolean => copied.includes(`${notices}/${file}`)))
  if (carriesNotices || copied.some((source: string): boolean => lastSegment(source) === STANDALONE_DIRECTORY)) {
    return []
  }
  const copiedFiles: string = files.map((file: string): string => `${notices ?? ''}/${file}`).join(' ')
  const line: string = notices === undefined ? `COPY ${standalone}/ ./` : `COPY ${copiedFiles} ./`
  return [
    `${dockerfile}: the final stage copies from the build context neither the standalone output, which carries the ` +
      `third-party notices, nor ${files.join(' and ')}, so the image ships without them; add "${line}" to the ` +
      `final stage${notices === undefined ? '' : PREREQUISITE}`,
  ]
}

/**
 * Copy the module's notices and the product license written beside them to the root of a standalone output, when the
 * module has them.
 * @param location the module's notices.
 * @param standalone the standalone output directory.
 */
export const carryNotices = (location: NoticesLocation, standalone: string): void => {
  for (const file of [NOTICES_FILE, PRODUCT_LICENSE_FILE]) {
    const generated: string = path.join(location.directory, file)
    if (existsSync(generated) && existsSync(standalone)) {
      copyFileSync(generated, path.join(standalone, file))
    }
  }
}

const idOf = (lgpl: LgplPackage): string => `${lgpl.name}@${lgpl.version}`

const nameSegments = (lgpl: LgplPackage): readonly string[] => lgpl.name.split('/')

// The directory pnpm's store names a package version by: the name with its scope separator encoded, then the version,
// then any peer suffix.
const isStoreEntryOf = (entry: string, lgpl: LgplPackage): boolean => {
  const prefix: string = `${lgpl.name.replace('/', '+')}@${lgpl.version}`
  return entry === prefix || entry.startsWith(`${prefix}_`) || entry.startsWith(`${prefix}(`)
}

// A package directory holds this version when its manifest says so, or, when the manifest was not shipped, when it
// sits in the pnpm store entry of this version.
const isOfVersion = (directory: string, lgpl: LgplPackage): boolean => {
  const manifest: unknown = readJson(path.join(directory, MANIFEST))
  if (manifest !== undefined) {
    const record: Record<string, unknown> = asRecord(manifest)
    return record['name'] === lgpl.name && record['version'] === lgpl.version
  }
  const segments: readonly string[] = directory.split(path.sep)
  const storeAt: number = segments.lastIndexOf(PNPM_STORE)
  return storeAt !== -1 && isStoreEntryOf(segments[storeAt + 1] ?? '', lgpl)
}

const entriesOf = (directory: string): readonly Dirent[] =>
  existsSync(directory) ? readdirSync(directory, { withFileTypes: true }) : []

// Every real directory beneath a root, symbolic links left unfollowed, so a pnpm layout is walked once and never in a
// loop.
const directoriesUnder = (root: string): readonly string[] =>
  entriesOf(root)
    .filter((entry: Dirent): boolean => entry.isDirectory())
    .flatMap((entry: Dirent): readonly string[] => {
      const directory: string = path.join(root, entry.name)
      return [directory, ...directoriesUnder(directory)]
    })

// A directory is a copy of the package when it sits at `node_modules/<name>` and holds its version.
const isCopyOf = (directory: string, lgpl: LgplPackage): boolean => {
  const tail: readonly string[] = [NODE_MODULES, ...nameSegments(lgpl)]
  const segments: readonly string[] = directory.split(path.sep)
  const isPlaced: boolean = tail.every(
    (segment: string, offset: number): boolean => segments[segments.length - tail.length + offset] === segment,
  )
  return isPlaced && isOfVersion(directory, lgpl)
}

/**
 * The copies of a package a standalone output carries, wherever its traced `node_modules` put them.
 * @param standalone the standalone output directory.
 * @param lgpl the package.
 * @returns the package directories.
 */
const shippedCopies = (standalone: string, lgpl: LgplPackage): readonly string[] =>
  directoriesUnder(standalone).filter((directory: string): boolean => isCopyOf(directory, lgpl))

// The installed copies of a package: the one the project links at its root, and every pnpm store entry of its version.
const installedCopies = (projectRoot: string, lgpl: LgplPackage): readonly string[] => {
  const modules: string = path.join(projectRoot, NODE_MODULES)
  const store: string = path.join(modules, PNPM_STORE)
  const candidates: readonly string[] = [
    path.join(modules, ...nameSegments(lgpl)),
    ...entriesOf(store)
      .filter((entry: Dirent): boolean => isStoreEntryOf(entry.name, lgpl))
      .map((entry: Dirent): string => path.join(store, entry.name, NODE_MODULES, ...nameSegments(lgpl))),
  ]
  const existing: readonly string[] = candidates.filter(
    (candidate: string): boolean => existsSync(candidate) && isOfVersion(realpathSync(candidate), lgpl),
  )
  return [...new Set(existing.map((candidate: string): string => realpathSync(candidate)))]
}

// The files of a package copy, relative to it, leaving out the packages an npm layout nests inside it.
const filesOf = (root: string, relative: string = ''): readonly string[] =>
  entriesOf(path.join(root, relative)).flatMap((entry: Dirent): readonly string[] => {
    const inner: string = path.join(relative, entry.name)
    if (entry.isDirectory()) {
      return entry.name === NODE_MODULES ? [] : filesOf(root, inner)
    }
    return entry.isFile() ? [inner] : []
  })

const isUnchanged = (copy: string, shipped: string, file: string): boolean => {
  const original: string = path.join(copy, file)
  return existsSync(original) && readFileSync(original).equals(readFileSync(path.join(shipped, file)))
}

// The first shipped file that differs from the installed copy closest to it, or undefined when one installed copy
// holds every shipped file byte for byte.
const modifiedFile = (shipped: string, installed: readonly string[]): string | undefined => {
  const files: readonly string[] = filesOf(shipped)
  const differing: readonly (string | undefined)[] = installed.map((copy: string): string | undefined =>
    files.find((file: string): boolean => !isUnchanged(copy, shipped, file)),
  )
  return differing.includes(undefined) ? undefined : differing[0]
}

const RULE: string = 'LGPL code must ship as its own unmodified package'

const copyProblem = (lgpl: LgplPackage, shipped: string, installed: readonly string[]): string | undefined => {
  const file: string | undefined = modifiedFile(shipped, installed)
  return file === undefined
    ? undefined
    : `${idOf(lgpl)} is licensed under LGPL alone and its copy at ${shipped} differs from the installed package at ${file}: ${RULE}`
}

// A package limited to some operating systems or processors carries a native binary, which no JavaScript bundler
// merges. One the output leaves out is not shipped at all, as with the libvips build of a platform the server does not
// run on, and shipping nothing under LGPL owes nothing.
const isPlatformPackage = (projectRoot: string, lgpl: LgplPackage): boolean =>
  installedCopies(projectRoot, lgpl).some((copy: string): boolean => {
    const manifest: Record<string, unknown> = asRecord(readJson(path.join(copy, MANIFEST)))
    return isArray(manifest['os']) || isArray(manifest['cpu'])
  })

const packageProblems = (projectRoot: string, standalone: string, lgpl: LgplPackage): readonly string[] => {
  const shipped: readonly string[] = shippedCopies(standalone, lgpl)
  if (shipped.length === 0 && isPlatformPackage(projectRoot, lgpl)) {
    return []
  }
  if (shipped.length === 0) {
    return [
      `${idOf(lgpl)} is licensed under LGPL alone and is missing from the standalone output ${standalone}, so the build bundled it rather than shipping it: ${RULE}`,
    ]
  }
  const installed: readonly string[] = installedCopies(projectRoot, lgpl)
  if (installed.length === 0) {
    return [
      `${idOf(lgpl)} is licensed under LGPL alone and is not installed in ${projectRoot}, so its shipped copy cannot be compared with the package: ${RULE}`,
    ]
  }
  return shipped.flatMap((copy: string): readonly string[] => {
    const problem: string | undefined = copyProblem(lgpl, copy, installed)
    return problem === undefined ? [] : [problem]
  })
}

/**
 * Why the packages a node project ships under LGPL alone are not shipped as their own unmodified packages.
 * @param projectRoot the node project, whose `node_modules` holds the installed packages.
 * @param standalone the standalone output directory, or undefined when the build produces none.
 * @param packages the packages the module ships under LGPL alone.
 * @returns one problem per package not shipped as installed, none when every one is.
 */
export const lgplProblems = (
  projectRoot: string,
  standalone: string | undefined,
  packages: readonly LgplPackage[],
): readonly string[] => {
  if (standalone === undefined || !existsSync(standalone)) {
    return packages
      .filter((lgpl: LgplPackage): boolean => !isPlatformPackage(projectRoot, lgpl))
      .map(
        (lgpl: LgplPackage): string =>
          `${idOf(lgpl)} is licensed under LGPL alone, and without a Next.js standalone output nothing keeps it as its own package: a bundler merges it into the product, while ${RULE}`,
      )
  }
  return packages.flatMap((lgpl: LgplPackage): readonly string[] => packageProblems(projectRoot, standalone, lgpl))
}
