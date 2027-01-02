// How an image that installs the packages of an unpublished harness gets them while it builds.
//
// A SNAPSHOT harness is never published: the build installs it from a registry on this machine's loopback, which no
// Docker build reaches. A container on Docker's default network is reached by every step of a build, whatever engine
// runs it, so the gate copies the packages into one and has it serve them for as long as the images build. A `RUN`
// reads where they are from an npm configuration mounted for that one step, which no layer of the image keeps, and
// every other package comes from the registry the Dockerfile itself configures. Each package is the one the lockfile
// records, since a frozen install compares its integrity.
import { createHash } from 'node:crypto'
import { HARNESS_PACKAGES } from '#src/harness-packages'
import { npmConfigOf, registryFor } from '#src/install/npmrc'
import { asRecord } from '#src/json-shapes'

/** The name a build reaches the registry by. */
export const REGISTRY_HOST: string = 'airness-registry'

/** The port it listens on, inside its container alone. */
export const REGISTRY_PORT: number = 4873

/** The directory of its container that holds what it serves. */
export const SERVED_DIRECTORY: string = '/served'

/** The identifier the mounted npm configuration is handed to Docker under. */
export const CONFIGURATION_SECRET: string = 'airness-npmrc'

const CONFIGURATION_PATH: string = '/run/airness/npmrc'
const ORIGIN: string = `http://${REGISTRY_HOST}:${String(REGISTRY_PORT)}/`
/** How the version of a package that was never published ends. */
export const SNAPSHOT_SUFFIX: string = '-SNAPSHOT'
const OK: number = 200
const NOT_FOUND: number = 404
/** What stands for a slash of the path in the name of a served file. */
export const SERVED_SEPARATOR: string = '~'

/**
 * What keeps the `.npmrc` of a project out of the image builds. While the project's own build runs, the file leads the
 * harness packages to the loopback of this machine, and npm and pnpm heed it before the mounted configuration.
 */
export const IGNORED_CONFIGURATION: string = '**/.npmrc'

/** What the registry serves, each file named after the path it answers, as the script below reads it. */
export type ServedFiles = ReadonlyMap<string, Buffer>

/** What a build needs to reach a running registry. */
export interface HarnessRegistry {
  /** The address of its container on Docker's default network. */
  readonly address: string
  /** Stops it and removes its container. */
  readonly close: () => void
}

/** The npm configuration a build step reads the harness packages by. */
export const REGISTRY_CONFIGURATION: string = `${[
  ...new Set<string>(HARNESS_PACKAGES.map((name: string): string => name.slice(0, name.indexOf('/')))),
]
  .map((scope: string): string => `${scope}:registry=${ORIGIN}`)
  .join('\n')}\n`

/**
 * The script that answers one request, which the container starts for each connection with the request on its standard
 * input. Every character of the path but those a package name or a version holds is replaced, so a request names a file
 * of the served directory or none.
 */
export const ANSWERING_SCRIPT: string = `read -r _ path _
while read -r header && [ "\${#header}" -gt 1 ]; do :; done
name=$(printf '%s' "\${path#/}" | sed 's/%2[fF]/\\//g; s/[^A-Za-z0-9._@\\/-]/_/g; s/\\//${SERVED_SEPARATOR}/g')
if [ -n "$name" ] && [ -f "${SERVED_DIRECTORY}/$name" ]; then
  printf 'HTTP/1.1 200 OK\\r\\nContent-Length: %s\\r\\nConnection: close\\r\\n\\r\\n' "$(wc -c < "${SERVED_DIRECTORY}/$name")"
  cat "${SERVED_DIRECTORY}/$name"
else
  printf 'HTTP/1.1 404 Not Found\\r\\nContent-Length: 0\\r\\nConnection: close\\r\\n\\r\\n'
fi
`

const servedName = (requestPath: string): string => requestPath.split('/').join(SERVED_SEPARATOR)

const tarballPath = (name: string, version: string): string =>
  `${name}/-/${name.slice(name.lastIndexOf('/') + 1)}-${version}.tgz`

const bytesOf = async (answer: Response): Promise<Buffer> => Buffer.from(await answer.arrayBuffer())

const WEB: ReadonlySet<string> = new Set<string>(['http:', 'https:'])

// An address as an error may show it: a registry of the user's own configuration can carry a password or a token.
const shown = (address: string): string => {
  const url: URL | undefined = URL.canParse(address) ? new URL(address) : undefined
  return url !== undefined && WEB.has(url.protocol)
    ? `${url.origin}${url.pathname}`
    : 'a registry without a web address'
}

const unread = (address: string, outcome: string): Error =>
  new Error(`${shown(address)} ${outcome} while the harness packages of the images were read`)

// What an address answers. The error of a request that failed is not passed on, because it quotes the whole address.
const asked = async (address: string): Promise<Response | undefined> => {
  try {
    return await fetch(address)
  } catch {
    return undefined
  }
}

// What an address answers, where it answers as expected.
const answerOf = async (address: string, expected: readonly number[]): Promise<Response> => {
  const answer: Response | undefined = await asked(address)
  if (answer === undefined) {
    throw unread(address, 'could not be asked')
  }
  if (!expected.includes(answer.status)) {
    throw unread(address, `answered ${String(answer.status)}`)
  }
  return answer
}

// One version of a package: its tarball, and its manifest with the address the registry of the images has it at.
const versionOf = async (
  name: string,
  version: string,
  manifest: unknown,
): Promise<{ readonly manifest: Readonly<Record<string, unknown>>; readonly tarball: Buffer }> => {
  const { tarball: address }: Record<string, unknown> = asRecord(asRecord(manifest)['dist'])
  const answer: Response = await answerOf(String(address), [OK])
  const tarball: Buffer = await bytesOf(answer)
  const integrity: string = `sha512-${createHash('sha512').update(tarball).digest('base64')}`
  return {
    manifest: { ...asRecord(manifest), dist: { integrity, tarball: `${ORIGIN}${tarballPath(name, version)}` } },
    tarball,
  }
}

const packageFiles = async (registry: string, name: string): Promise<readonly (readonly [string, Buffer])[]> => {
  const answer: Response = await answerOf(`${registry}${name.replace('/', '%2f')}`, [OK, NOT_FOUND])
  if (answer.status === NOT_FOUND) {
    return []
  }
  const document: Record<string, unknown> = asRecord(await answer.json())
  const versions: readonly (readonly [string, Awaited<ReturnType<typeof versionOf>>])[] = await Promise.all(
    Object.entries(asRecord(document['versions']))
      .filter(([version]: readonly [string, unknown]): boolean => version.endsWith(SNAPSHOT_SUFFIX))
      .map(async ([version, manifest]: readonly [string, unknown]) => [
        version,
        await versionOf(name, version, manifest),
      ]),
  )
  const described: Readonly<Record<string, unknown>> = {
    ...document,
    versions: Object.fromEntries(versions.map(([version, { manifest }]) => [version, manifest])),
  }
  return versions.length === 0
    ? []
    : [
        [servedName(name), Buffer.from(JSON.stringify(described))],
        ...versions.map(([version, { tarball }]): readonly [string, Buffer] => [
          servedName(tarballPath(name, version)),
          tarball,
        ]),
      ]
}

/**
 * Every SNAPSHOT package of the harness a node project installs, read from the registry its `.npmrc` routes them to,
 * which the build serves them from.
 * @param projectRoot the node project's directory.
 * @returns the document of each package and the tarball of each of its versions, none when the registry holds none.
 * @throws {Error} when the registry cannot be read.
 */
export const servedFiles = async (projectRoot: string): Promise<ServedFiles> => {
  const config: ReturnType<typeof npmConfigOf> = npmConfigOf(projectRoot)
  const files: readonly (readonly (readonly [string, Buffer])[])[] = await Promise.all(
    HARNESS_PACKAGES.map(
      async (name: string): Promise<readonly (readonly [string, Buffer])[]> =>
        await packageFiles(registryFor(config, name), name),
    ),
  )
  return new Map<string, Buffer>(files.flat())
}

// A word that opens a document a later line ends, as Docker reads it: `<<EOF`, `<<-EOF`, `<<"EOF"` or `3<<EOF`.
const DOCUMENT: RegExp = /(?:^|\s)\d*<<(?<tabs>-?)(?<mark>["']?)(?<end>[^\s<"'-][^\s<"']*)\k<mark>(?=\s|$)/gu
const WITH_DOCUMENT: RegExp = /^\s*(?:RUN|COPY|ADD)\s/iu
const RUN_INSTRUCTION: RegExp = /^\s*RUN(?=\s)/iu
const CONTINUED: RegExp = /\\\s*$/u
const SKIPPED: RegExp = /^\s*(?:#|$)/u

/** Where the reading of a Dockerfile is, a line at a time. */
interface Reading {
  readonly lines: readonly string[]
  /** The text of the instruction a trailing backslash continues, undefined between two instructions. */
  readonly open: string | undefined
  /** What ends each document still open, in order. */
  readonly ends: readonly DocumentEnd[]
}

/** The line that ends a document, and whether tabs may stand before it. */
interface DocumentEnd {
  readonly line: string
  readonly mayIndent: boolean
}

const isEnd = (end: DocumentEnd, line: string): boolean =>
  (end.mayIndent ? line.replace(/^\t+/u, '') : line).trimEnd() === end.line

// The documents an instruction opens. What only looks like one, as a shift of bits or a word in quotation marks does, has
// no line further on that ends it.
const documentEndsOf = (instruction: string, rest: readonly string[]): readonly DocumentEnd[] =>
  (WITH_DOCUMENT.test(instruction) ? [...instruction.matchAll(DOCUMENT)] : [])
    .map(
      ({ groups }: RegExpExecArray): DocumentEnd => ({
        line: groups?.['end'] ?? '',
        mayIndent: groups?.['tabs'] === '-',
      }),
    )
    .filter((end: DocumentEnd): boolean => rest.some((line: string): boolean => isEnd(end, line)))

const MOUNT: string = `--mount=type=secret,id=${CONFIGURATION_SECRET},target=${CONFIGURATION_PATH},mode=0444,required=true`

const routedLines = (line: string): readonly string[] =>
  RUN_INSTRUCTION.test(line)
    ? [
        `ARG NPM_CONFIG_USERCONFIG=${CONFIGURATION_PATH}`,
        line.replace(RUN_INSTRUCTION, (run: string): string => `${run} ${MOUNT}`),
      ]
    : [line]

const readLine = (reading: Reading, line: string, rest: readonly string[]): Reading => {
  const [end, ...others] = reading.ends
  if (end !== undefined) {
    return { ...reading, lines: [...reading.lines, line], ends: isEnd(end, line) ? others : reading.ends }
  }
  if (SKIPPED.test(line)) {
    return { ...reading, lines: [...reading.lines, line] }
  }
  const instruction: string = `${reading.open ?? ''}${line.replace(CONTINUED, ' ')}`
  const isContinued: boolean = CONTINUED.test(line)
  return {
    lines: [...reading.lines, ...(reading.open === undefined ? routedLines(line) : [line])],
    open: isContinued ? instruction : undefined,
    ends: isContinued ? [] : documentEndsOf(instruction, rest),
  }
}

/**
 * A Dockerfile whose every `RUN` reads the harness packages from the registry of the gate. An argument names the
 * configuration, since unlike a variable of `ENV` the image does not keep it.
 * @param dockerfile the Dockerfile's text.
 * @returns the text to build from, the same text when no instruction of it runs a command.
 */
export const routedDockerfile = (dockerfile: string): string =>
  dockerfile
    .split('\n')
    .reduce<Reading>(
      (reading: Reading, line: string, index: number, all: readonly string[]): Reading =>
        readLine(reading, line, all.slice(index + 1)),
      { lines: [], open: undefined, ends: [] },
    )
    .lines.join('\n')
