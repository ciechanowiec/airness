// The files a product ships against the packages a node project installs, in temporary working trees with a lockfile,
// a virtual store and a module's compiled output.

import { mkdirSync, writeFileSync } from 'node:fs'
import path from 'node:path'
import { describe, expect, it } from 'vitest'
import type { GateResult } from '@/gate-result.js'
import { developmentCopies } from '@/run/development-copies.js'
import { developmentDrawings } from '@/run/development-drawings.js'
import { build } from '@/run/gate-build.js'
import { packedOutputsOf } from '@/run/shipped-licenses.js'
import { memberAt, removeProject, temporaryProject } from '../helpers/temporary-project.js'

// A font file is far above the smallest file judged.
const bytes = (seed: string): string => seed.repeat(Math.ceil(2048 / seed.length))

const PRODUCTION_FONT: string = bytes('production font ')
const DEVELOPMENT_FONT: string = bytes('development font ')
const LICENSE_TEXT: string = bytes('Permission is hereby granted ')
const SMALL: string = 'a few bytes\n'

// Drawings of icons, each long enough to be told from the one of another set.
const HOUSE: string = `<path d="M15 21v-8a1 1 0 0 0-1-1h-4a1 1 0 0 0-1 1v8" />\n  <path d="M3 10a2 2 0 0 1 .709-1.528l7-6a2 2 0 0 1 2.582 0l7 6A2 2 0 0 1 21 10v9" />`
const BELL: string = `<path d="M10.268 21a2 2 0 0 0 3.464 0" />\n  <path d="M3.262 15.326A1 1 0 0 0 4 17h16a1 1 0 0 0 .74-1.673C19.41 13.956 18 12.499 18 8" />`
const ARROW: string = '<path d="M5 12h14" />'
const icon = (drawing: string): string => `<!-- a license -->\n<svg\n  viewBox="0 0 24 24"\n>\n  ${drawing}\n</svg>\n`

const LOCKFILE: string = [
  "lockfileVersion: '9.0'",
  'importers:',
  '  .:',
  '    dependencies:',
  '      fonts-shipped:',
  '        specifier: 1.0.0',
  '        version: 1.0.0',
  '    devDependencies:',
  '      fonts-tooling:',
  '        specifier: 1.0.0',
  '        version: 1.0.0',
  '      bundler:',
  '        specifier: 2.0.0',
  '        version: 2.0.0',
  'packages:',
  '  fonts-shipped@1.0.0:',
  '    resolution: {integrity: sha512-abc}',
  '  fonts-tooling@1.0.0:',
  '    resolution: {integrity: sha512-def}',
  '  bundler@2.0.0:',
  '    resolution: {integrity: sha512-ghi}',
  '',
].join('\n')

const stored = (name: string, version: string, files: Readonly<Record<string, string>>): Record<string, string> => {
  const directory: string = `node_modules/.pnpm/${name}@${version}/node_modules/${name}`
  return Object.fromEntries([
    [`${directory}/package.json`, JSON.stringify({ name, version })],
    ...Object.entries(files).map(([file, text]: readonly [string, string]): readonly [string, string] => [
      `${directory}/${file}`,
      text,
    ]),
  ])
}

const PROJECT: Readonly<Record<string, string>> = {
  'package.json': '{"name":"shop","private":true}\n',
  'pnpm-lock.yaml': LOCKFILE,
  ...stored('fonts-shipped', '1.0.0', { 'files/sans.woff2': PRODUCTION_FONT }),
  ...stored('fonts-tooling', '1.0.0', {
    'files/mono.woff2': DEVELOPMENT_FONT,
    LICENSE: LICENSE_TEXT,
  }),
  // A development package holding a copy of the production font, as a tool's own assets may.
  ...stored('bundler', '2.0.0', {
    'assets/sans.woff2': PRODUCTION_FONT,
    'assets/tiny.txt': SMALL,
  }),
}

const OUTPUT: string = 'target/classes'
const NOTICES: string = 'target/airness/notices'
const MODULE_RESULTS: string = 'target/airness/node/module'

const inProject = (files: Readonly<Record<string, string>>, use: (root: string) => void): void => {
  const root: string = temporaryProject(files)
  try {
    use(root)
  } finally {
    removeProject(root)
  }
}

describe('developmentCopies', () => {
  it('names a shipped file only a development package holds, with the package file it copies', () => {
    inProject({ ...PROJECT, [`${OUTPUT}/static/mono.woff2`]: DEVELOPMENT_FONT }, (root: string): void => {
      expect(developmentCopies(root, [path.join(root, OUTPUT)])).toEqual([
        'target/classes/static/mono.woff2 is byte for byte files/mono.woff2 of fonts-tooling@1.0.0, which the node ' +
          'project installs for development only; declare the package in dependencies, so the third-party notices ' +
          'name it',
      ])
    })
  })

  it('passes a file a production package holds, even when a development package holds it too', () => {
    inProject({ ...PROJECT, [`${OUTPUT}/static/sans.woff2`]: PRODUCTION_FONT }, (root: string): void => {
      expect(developmentCopies(root, [path.join(root, OUTPUT)])).toEqual([])
    })
  })

  it('passes a small file and a copy of a package license, which unrelated packages and products share', () => {
    inProject(
      {
        ...PROJECT,
        [`${OUTPUT}/tiny.txt`]: SMALL,
        [`${OUTPUT}/META-INF/LICENSE`]: LICENSE_TEXT,
      },
      (root: string): void => {
        expect(developmentCopies(root, [path.join(root, OUTPUT)])).toEqual([])
      },
    )
  })

  it('passes a file no installed package holds, an absent directory, and a project with no lockfile', () => {
    inProject({ ...PROJECT, [`${OUTPUT}/app.js`]: bytes('the bundle ') }, (root: string): void => {
      expect(developmentCopies(root, [path.join(root, OUTPUT), path.join(root, 'absent')])).toEqual([])
    })
    const { 'pnpm-lock.yaml': _, ...unlocked } = PROJECT
    inProject({ ...unlocked, [`${OUTPUT}/mono.woff2`]: DEVELOPMENT_FONT }, (root: string): void => {
      expect(developmentCopies(root, [path.join(root, OUTPUT)])).toEqual([])
    })
  })
})

const drawingProblem = (file: string): string =>
  `${file} holds the drawing of icons/home.svg and 1 more of fonts-tooling@1.0.0, which the node project installs ` +
  'for development only; declare the package in dependencies, so the third-party notices name it'

describe('developmentDrawings', () => {
  const icons: Readonly<Record<string, string>> = {
    ...PROJECT,
    ...stored('fonts-shipped', '1.0.0', { 'icons/bell.svg': icon(BELL) }),
    ...stored('fonts-tooling', '1.0.0', {
      'icons/arrow.svg': icon(ARROW),
      'icons/bell.svg': icon(BELL),
      'icons/home.svg': icon(HOUSE),
      'icons/house.svg': icon(HOUSE),
      'icons/broken.svg': HOUSE,
    }),
  }
  it('names a sprite and a page that hold a drawing only a development package has, whatever its white space', () => {
    const symbol: string = `<svg><symbol id="house" stroke="currentColor">${HOUSE.replace('\n  ', '')}</symbol></svg>`
    inProject(
      {
        ...icons,
        [`${OUTPUT}/static/sprite.svg`]: symbol,
        [`${OUTPUT}/templates/home.html`]: `<p>${icon(HOUSE)}</p>`,
      },
      (root: string): void => {
        expect(developmentDrawings(root, [path.join(root, OUTPUT)])).toEqual([
          drawingProblem('target/classes/static/sprite.svg'),
          drawingProblem('target/classes/templates/home.html'),
        ])
      },
    )
  })

  it('passes a drawing a production package holds too, a short one, and one in a file that draws nothing', () => {
    inProject(
      {
        ...icons,
        [`${OUTPUT}/static/sprite.svg`]: `<svg>${BELL}${ARROW}</svg>`,
        [`${OUTPUT}/static/notes.txt`]: HOUSE,
      },
      (root: string): void => {
        expect(developmentDrawings(root, [path.join(root, OUTPUT), path.join(root, 'absent')])).toEqual([])
      },
    )
  })

  it('reads nothing where no file draws, or without a lockfile or a store', () => {
    const sprite: Readonly<Record<string, string>> = {
      [`${OUTPUT}/static/sprite.svg`]: icon(HOUSE),
    }
    const { 'pnpm-lock.yaml': _, ...unlocked } = icons
    const trees: readonly Readonly<Record<string, string>>[] = [
      icons,
      { ...unlocked, ...sprite },
      { 'pnpm-lock.yaml': LOCKFILE, ...sprite },
    ]
    for (const tree of trees) {
      inProject(tree, (root: string): void => {
        expect(developmentDrawings(root, [path.join(root, OUTPUT)])).toEqual([])
      })
    }
  })
})

describe('the packed outputs the components file names', () => {
  it('reads the directories, and none where the module lists no component', () => {
    inProject(
      {
        [`${NOTICES}/components.json`]: JSON.stringify({
          contract: 1,
          components: [],
          outputs: ['/work/classes'],
        }),
      },
      (root: string): void => {
        expect(
          packedOutputsOf({
            directory: path.join(root, NOTICES),
            projectKey: '.',
          }),
        ).toEqual(['/work/classes'])
      },
    )
    inProject({}, (root: string): void => {
      expect(
        packedOutputsOf({
          directory: path.join(root, NOTICES),
          projectKey: '.',
        }),
      ).toEqual([])
    })
  })
})

describe('build in a node project whose module packs its compiled output', () => {
  it('fails a file of the compiled output only a development package holds', () => {
    inProject({ ...PROJECT, [`${OUTPUT}/static/mono.woff2`]: DEVELOPMENT_FONT }, (root: string): void => {
      mkdirSync(path.join(root, NOTICES), { recursive: true })
      writeFileSync(
        path.join(root, NOTICES, 'components.json'),
        JSON.stringify({
          contract: 1,
          components: [],
          outputs: [path.join(root, OUTPUT)],
        }),
      )
      const result: GateResult = build(memberAt(root), {
        evidenceDirectory: path.join(root, MODULE_RESULTS),
      })
      expect(result).toMatchObject({
        ok: false,
        summary: 'the product ships files of packages the node project installs for development only',
      })
      expect(result.findings).toEqual([expect.stringContaining('target/classes/static/mono.woff2')])
    })
  })
})
