// The Dockerfiles that build a member: every one in the member's own directory, without those of a member nested
// in it, as a commit would carry them. The image gate builds and boots each, and a stack layer reads them for what
// an image needs at build time, so both name the same files. The dev container's Dockerfile, under .devcontainer,
// builds the environment the member is developed in rather than an image the member ships, so it is none of them.
import { existsSync } from 'node:fs'
import path from 'node:path'
import { isArray } from '#src/json-shapes'
import type { Member } from '#src/project'
import { memberFiles } from '#src/source-selection'
import { workingTreeFiles } from '#src/working-tree'

// The directory of the dev container, which the Development Container Specification names.
const DEVELOPMENT_CONTAINER: string = '.devcontainer/'

/**
 * Whether a path names a Dockerfile.
 * @param file a path.
 * @returns true for `Dockerfile`, `Dockerfile.<name>` and `<name>.Dockerfile`.
 */
export const isDockerfile = (file: string): boolean => {
  const name: string = file.slice(file.lastIndexOf('/') + 1)
  return name === 'Dockerfile' || name.endsWith('.Dockerfile') || name.startsWith('Dockerfile.')
}

/**
 * The Dockerfiles that build a member.
 * @param member the member.
 * @returns their paths relative to the member's directory, sorted.
 */
export const memberDockerfiles = (member: Member): readonly string[] =>
  memberFiles(workingTreeFiles(member.root), member.siblingPaths).filter(
    (file: string): boolean =>
      isDockerfile(file) && !file.startsWith(DEVELOPMENT_CONTAINER) && existsSync(path.join(member.root, file)),
  )

/** A C library a native package is built against, as pnpm names it. */
export type CLibrary = 'glibc' | 'musl'

const FROM_INSTRUCTION: RegExp = /^FROM\s+(?:--\S+\s+)*(?<image>\S+)(?:\s+AS\s+(?<name>\S+))?$/iu
const ALPINE: RegExp = /alpine/iu

// A stage of a Dockerfile: the image or the earlier stage it starts from, and its own name, empty without one.
interface Stage {
  readonly from: string
  readonly name: string
}

const stagesOf = (dockerfile: string): readonly Stage[] =>
  instructions(dockerfile)
    .map((line: string): RegExpExecArray | null => FROM_INSTRUCTION.exec(line))
    .filter((match: RegExpExecArray | null): match is RegExpExecArray => match !== null)
    .map(
      (match: RegExpExecArray): Stage => ({
        from: match.groups?.['image'] ?? '',
        name: (match.groups?.['name'] ?? '').toLowerCase(),
      }),
    )

// The image the last of the stages is built on, through any earlier stage it starts from.
const baseOf = (stages: readonly Stage[]): string => {
  const from: string = stages.at(-1)?.from ?? ''
  const earlier: number = stages
    .slice(0, -1)
    .findLastIndex((stage: Stage): boolean => stage.name === from.toLowerCase())
  return earlier === -1 ? from : baseOf(stages.slice(0, earlier + 1))
}

/**
 * The C library the image of a Dockerfile runs on: musl on Alpine Linux, and glibc on every other base.
 * @param dockerfile the Dockerfile's text.
 * @returns the library of the image the final stage is built on, through any earlier stage it starts from.
 */
export const cLibraryOf = (dockerfile: string): CLibrary =>
  ALPINE.test(baseOf(stagesOf(dockerfile))) ? 'musl' : 'glibc'

// A command that installs packages from a registry, as each package manager spells it: `npm ci`, `npm install` and
// `npm i`, `pnpm install`, `pnpm i`, `pnpm add`, `pnpm fetch` and `pnpm deploy`, `yarn` alone, `yarn install` and
// `yarn add`, and `bun install`, `bun i` and `bun add`.
const PACKAGE_INSTALLS: readonly RegExp[] = [
  /\bnpm\s+(?:ci|install|i)\b/u,
  /\bpnpm\s+(?:install|i|add|fetch|deploy)\b/u,
  /\byarn\s+(?:install|add)\b/u,
  /\byarn\s*(?:$|&&|;|\|)/u,
  /\bbun\s+(?:install|i|add)\b/u,
]

// Every instruction, with the lines a trailing backslash continues joined to it and every comment and blank line left
// out.
const instructions = (dockerfile: string): readonly string[] =>
  dockerfile
    .replaceAll(/\\\r?\n/gu, ' ')
    .split(/\r?\n/u)
    .map((line: string): string => line.trim())
    .filter((line: string): boolean => line !== '' && !line.startsWith('#'))

// A `RUN` instruction.
const runInstructions = (dockerfile: string): readonly string[] =>
  instructions(dockerfile).filter((line: string): boolean => /^RUN\s/iu.test(line))

/**
 * Whether a Dockerfile installs packages from a registry while it builds.
 * @param dockerfile the Dockerfile's text.
 * @returns true when one of its `RUN` instructions runs a package manager's install.
 */
export const doesInstallPackages = (dockerfile: string): boolean =>
  runInstructions(dockerfile).some((instruction: string): boolean =>
    PACKAGE_INSTALLS.some((install: RegExp): boolean => install.test(instruction)),
  )

/** A `COPY` instruction of a Dockerfile's final stage. */
export interface StageCopy {
  /** Whether it copies from the build context, rather than from another stage or an image with `--from`. */
  readonly fromContext: boolean
  /** The paths it copies, relative to the build context, without a leading `./` or `/` or a trailing `/` or `/.`. */
  readonly sources: readonly string[]
}

const COPY_INSTRUCTION: RegExp = /^COPY\s/iu
const FLAG_PREFIX: string = '--'
const FROM_FLAG: RegExp = /^--from=/iu

// A source as Docker resolves it against the build context, which a leading `./` or `/`, a trailing `/` or `/.`, and an
// empty or `.` segment between two others leave unchanged.
const normalised = (source: string): string =>
  source
    .split('/')
    .filter((segment: string): boolean => segment !== '' && segment !== '.')
    .join('/')

// The paths of a `COPY` in its JSON form, none when it is no JSON array.
const jsonPaths = (text: string): readonly string[] => {
  try {
    const parsed: unknown = JSON.parse(text)
    return isArray(parsed) ? parsed.map(String) : []
  } catch {
    return []
  }
}

// The flags and the paths of a `COPY`, in its shell form or in its JSON form, which follows the flags.
const copyOf = (instruction: string): StageCopy | undefined => {
  if (!COPY_INSTRUCTION.test(instruction)) {
    return undefined
  }
  const words: readonly string[] = instruction.split(/\s+/u).slice(1)
  const firstPath: number = words.findIndex((word: string): boolean => !word.startsWith(FLAG_PREFIX))
  const flags: readonly string[] = firstPath === -1 ? words : words.slice(0, firstPath)
  const rest: string = words.slice(flags.length).join(' ')
  const paths: readonly string[] = rest.startsWith('[') ? jsonPaths(rest) : rest.split(' ')
  return {
    fromContext: !flags.some((flag: string): boolean => FROM_FLAG.test(flag)),
    sources: paths.slice(0, -1).map((source: string): string => normalised(source)),
  }
}

/**
 * The `COPY` instructions of a Dockerfile's final stage, the one Docker builds when no target is named.
 * @param dockerfile the Dockerfile's text.
 * @returns each copy, with whether it reads the build context and the paths it copies.
 */
export const finalStageCopies = (dockerfile: string): readonly StageCopy[] => {
  const all: readonly string[] = instructions(dockerfile)
  const start: number = all.findLastIndex((line: string): boolean => /^FROM\s/iu.test(line))
  return all
    .slice(start + 1)
    .map((instruction: string): StageCopy | undefined => copyOf(instruction))
    .filter((copy: StageCopy | undefined): copy is StageCopy => copy !== undefined)
}
