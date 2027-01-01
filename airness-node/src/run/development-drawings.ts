// A build script that assembles an icon sprite, or a template that holds an icon inline, ships the drawing of an SVG
// file in a file of another name and other bytes, which a comparison of whole files passes. The drawing, what stands
// between the tags of the svg element, survives such a build, so it is looked for in the text the product ships.
// White space is left out of the comparison, since a build may drop it. Short drawings are passed over, since icon
// sets draw an arrow or a cross alike, and so is a drawing a production package holds too.
import { existsSync, readFileSync } from 'node:fs'
import path from 'node:path'
import { type InstalledPackage, installedPackages } from '#src/install/installed-packages'
import { filesUnder, productionOf, type SizedFile } from './development-copies.js'

/** The shortest drawing judged, without white space: below it, unrelated icon sets draw the same lines. */
const MINIMUM_LENGTH: number = 100

const SVG_FILE: RegExp = /\.svg$/iu

const DRAWING_CARRIERS: RegExp = /\.(?:svg|html?|[cm]?js)$/iu

const SVG_ELEMENT: RegExp = /<svg\b[^>]*>(?<drawing>.*)<\/svg>/su

/** One text file the product ships, without its white space. */
interface ShippedText {
  readonly file: string
  readonly text: string
}

/** One drawing of an installed package, and the file and the package that hold it. */
interface Drawing {
  readonly text: string
  readonly file: string
  readonly owner: string
}

const withoutSpace = (text: string): string => text.replaceAll(/\s+/gu, '')

const textOf = (file: string): string => withoutSpace(readFileSync(file, 'utf8'))

const drawingOf = (file: string): string =>
  withoutSpace(SVG_ELEMENT.exec(readFileSync(file, 'utf8'))?.groups?.['drawing'] ?? '')

const drawingsOf = (entry: InstalledPackage): readonly Drawing[] =>
  filesUnder(entry.directory)
    .filter(({ file }: SizedFile): boolean => SVG_FILE.test(file))
    .map(
      ({ file }: SizedFile): Drawing => ({
        text: drawingOf(file),
        file: path.relative(entry.directory, file),
        owner: `${entry.name}@${entry.version}`,
      }),
    )
    .filter((drawing: Drawing): boolean => drawing.text.length >= MINIMUM_LENGTH)

const shippedTexts = (shipped: readonly string[]): readonly ShippedText[] =>
  shipped
    .filter((directory: string): boolean => existsSync(directory))
    .flatMap((directory: string): readonly SizedFile[] => filesUnder(directory))
    .filter(({ file }: SizedFile): boolean => DRAWING_CARRIERS.test(file))
    .map(({ file }: SizedFile): ShippedText => ({ file, text: textOf(file) }))

// One finding for each package whose drawings a shipped file holds, naming the first of them.
const findingsOf = (place: string, held: readonly Drawing[]): readonly string[] =>
  [...new Set(held.map((drawing: Drawing): string => drawing.owner))].flatMap((owner: string): readonly string[] => {
    const [first, ...others]: readonly Drawing[] = held.filter((drawing: Drawing): boolean => drawing.owner === owner)
    const more: string = others.length === 0 ? '' : ` and ${String(others.length)} more`
    return first === undefined
      ? []
      : [
          `${place} holds the drawing of ${first.file}${more} of ` +
            `${owner}, which the node project installs for development only; declare the package in dependencies, so ` +
            'the third-party notices name it',
        ]
  })

/**
 * Every shipped file that holds a drawing only a development-only package of the node project has.
 * @param projectRoot the node project directory, whose lockfile and store are read.
 * @param shipped the directories the product carries whole, which need not exist.
 * @returns one finding per such file and package, in directory order, none when the project's lockfile or store is
 * unreadable.
 */
export const developmentDrawings = (projectRoot: string, shipped: readonly string[]): readonly string[] => {
  const texts: readonly ShippedText[] = shippedTexts(shipped)
  const production: ReadonlySet<string> | undefined = productionOf(projectRoot)
  if (production === undefined || texts.length === 0) {
    return []
  }
  const drawings: readonly Drawing[] = (installedPackages(projectRoot) ?? []).flatMap(
    (entry: InstalledPackage): readonly Drawing[] => drawingsOf(entry),
  )
  const named: ReadonlySet<string> = new Set(
    drawings
      .filter((drawing: Drawing): boolean => production.has(drawing.owner))
      .map((drawing: Drawing): string => drawing.text),
  )
  const unnamed: readonly Drawing[] = drawings.filter((drawing: Drawing): boolean => !named.has(drawing.text))
  return texts.flatMap(({ file, text }: ShippedText): readonly string[] =>
    findingsOf(
      path.relative(projectRoot, file),
      unnamed.filter((drawing: Drawing): boolean => text.includes(drawing.text)),
    ),
  )
}
