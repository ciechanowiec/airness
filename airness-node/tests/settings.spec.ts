import { describe, expect, it } from 'vitest'
import { accessibilityLevels } from '@/accessibility-levels.js'
import {
  DEFAULT_SOURCE_ROOTS,
  type DeclaredExclusion,
  isHonouredExclusion,
  LAYOUT_MINIMUM_GAP,
  readSettings,
  type Settings,
} from '@/settings.js'
import {
  ACCESSIBILITY_ROUTE_BUDGET,
  BUNDLE_BUDGET_BYTES,
  DOCUMENT_BUDGET_BYTES,
  LAYER_AREA_BUDGET,
} from '@/settings-ceilings.js'
import {
  accessibilityLevelFindings,
  findConvenienceExclusions,
  findUnreachedExclusions,
  findUnreachedExclusionsBySetting,
  retiredSettings,
} from '@/settings-findings.js'

const REASON: string = 'written by the API client generator'

describe('reading the airness block of package.json', () => {
  it('gives a project that declares nothing the strict defaults', () => {
    const settings: Settings = readSettings({ name: 'shop' })
    expect(settings.sourceRoots).toEqual(DEFAULT_SOURCE_ROOTS)
    expect(settings.generatedArtefacts).toEqual([])
    expect(settings.frameworkGlue).toEqual([])
    expect(settings.declaredExclusions).toEqual([])
  })

  it('adds declared source roots to the defaults rather than replacing them', () => {
    expect(readSettings({ airness: { sourceRoots: ['lib', 'src'] } }).sourceRoots).toEqual([
      ...DEFAULT_SOURCE_ROOTS,
      'lib',
    ])
  })

  it('reads each declared root in the one spelling the gates match, and keeps a root that escapes for refusal', () => {
    expect(
      readSettings({ airness: { sourceRoots: ['lib/', './tools', 'src/', '.', '../shared'] } }).sourceRoots,
    ).toEqual([...DEFAULT_SOURCE_ROOTS, 'lib', 'tools', '.', '../shared'])
  })

  it('tells a project to delete a setting the harness no longer reads, whatever value it gives', () => {
    const repair: string =
      'package.json airness.productionDeadCode: the production run of the knip gate always happens, so the key ' +
      'changes nothing; delete it'
    expect(retiredSettings({ airness: { productionDeadCode: true } })).toEqual([repair])
    expect(retiredSettings({ airness: { productionDeadCode: false } })).toEqual([repair])
    expect(retiredSettings({ airness: { sourceRoots: ['lib'] } })).toEqual([])
    expect(retiredSettings({ name: 'shop' })).toEqual([])
  })

  it('counts as production entry points the layer entries, then only the declared ones that give a reason', () => {
    const settings: Settings = readSettings(
      {
        airness: {
          productionEntries: [{ pattern: 'scripts/migrate.ts', reason: 'the start script runs it' }, 'scripts/seed.ts'],
        },
      },
      [{ generatedArtefacts: [], frameworkGlue: [], javascriptRuntimes: [], productionEntries: ['src/app.config.ts'] }],
    )
    expect(settings.productionEntries).toEqual(['src/app.config.ts', 'scripts/migrate.ts'])
    expect(findConvenienceExclusions(settings.declaredExclusions)).toEqual([
      'productionEntries entry "scripts/seed.ts" states no reason; ' +
        'an exclusion is granted by file role, so the role must be written down',
    ])
  })

  it('reports a declared production entry point that names no file in the words of an entry point', () => {
    const settings: Settings = readSettings({
      airness: { productionEntries: [{ pattern: 'scripts/gone.ts', reason: 'the start script runs it' }] },
    })
    expect(findUnreachedExclusionsBySetting(settings.declaredExclusions, ['scripts/migrate.ts'])).toEqual([
      'productionEntries entry "scripts/gone.ts" names no file; ' +
        'an entry point that matches nothing records a decision with no effect',
    ])
    expect(findUnreachedExclusionsBySetting(settings.declaredExclusions, ['scripts/gone.ts'])).toEqual([])
  })

  it('falls back to the defaults on a malformed value rather than widening a rule', () => {
    const settings: Settings = readSettings({ airness: { sourceRoots: 'lib', generatedArtefacts: [1] } })
    expect(settings.sourceRoots).toEqual(DEFAULT_SOURCE_ROOTS)
    expect(settings.generatedArtefacts).toEqual([])
  })

  it('reads no other key than airness', () => {
    expect(readSettings({ other: { generatedArtefacts: [{ pattern: 'src/api/**', reason: REASON }] } })).toEqual(
      readSettings({}),
    )
  })

  it('honours a generated-file role only with a reason', () => {
    const settings: Settings = readSettings({
      airness: { generatedArtefacts: [{ pattern: 'src/api/**', reason: REASON }, 'src/other/**'] },
    })
    expect(settings.generatedArtefacts).toEqual(['src/api/**'])
    expect(findConvenienceExclusions(settings.declaredExclusions)).toEqual([
      'generatedArtefacts entry "src/other/**" states no reason; an exclusion is granted by file role, ' +
        'so the role must be written down',
    ])
  })

  it('honours a JavaScript allowlist entry only with the engine that runs it', () => {
    const declared: Settings = readSettings({
      airness: { javascriptAllowlist: [{ pattern: '^edge/', reason: REASON, runtime: 'node' }] },
    })
    const undeclared: Settings = readSettings({
      airness: { javascriptAllowlist: [{ pattern: '^edge/', reason: REASON }] },
    })
    expect(declared.javascriptAllowlist).toContain('^edge/')
    expect(undeclared.javascriptAllowlist).not.toContain('^edge/')
    expect(undeclared.declaredExclusions.every(isHonouredExclusion)).toBe(false)
  })
})

describe('an exclusion that reaches nothing', () => {
  it('is reported by the setting and pattern it was declared under', () => {
    const settings: Settings = readSettings({ airness: { frameworkGlue: [{ pattern: 'src/app/**', reason: REASON }] } })
    expect(findUnreachedExclusions(settings.declaredExclusions, ['src/lib/read.ts'])).toEqual([
      'frameworkGlue entry "src/app/**" excludes nothing; it matches no file the gate would have judged, ' +
        'so it records a decision with no effect',
    ])
    expect(findUnreachedExclusions(settings.declaredExclusions, ['src/app/page.ts'])).toEqual([])
  })
})

describe('the application settings', () => {
  it('defaults every application setting to the strict end', () => {
    expect(readSettings({})).toMatchObject({
      serve: undefined,
      serverUrl: 'http://localhost:3000',
      bundleBudgetBytes: BUNDLE_BUDGET_BYTES,
      documentBudgetBytes: DOCUMENT_BUDGET_BYTES,
      accessibilitySkipRoutes: [],
      unprivilegedRoutes: [],
      scanExemptions: [],
      accessibilityRouteBudget: ACCESSIBILITY_ROUTE_BUDGET,
      layerAreaBudget: LAYER_AREA_BUDGET,
      layoutMinimumGap: LAYOUT_MINIMUM_GAP,
      layoutViewports: [],
      pureLogicRoots: [],
    })
  })

  it('holds target size, text contrast and focus under pinned content to AA unless the project raises one', () => {
    expect(accessibilityLevels(readSettings({}))).toEqual({ targetSize: 'AA', contrast: 'AA', focusObscured: 'AA' })
    expect(accessibilityLevels(readSettings({ airness: { accessibilityTargetSize: 'AAA' } }))).toEqual({
      targetSize: 'AAA',
      contrast: 'AA',
      focusObscured: 'AA',
    })
    expect(accessibilityLevels(readSettings({ airness: { accessibilityContrast: 'AAA' } }))).toEqual({
      targetSize: 'AA',
      contrast: 'AAA',
      focusObscured: 'AA',
    })
    expect(accessibilityLevels(readSettings({ airness: { accessibilityFocusObscured: 'AAA' } }))).toEqual({
      targetSize: 'AA',
      contrast: 'AA',
      focusObscured: 'AAA',
    })
  })

  it('reports a level that names neither AA nor AAA, which would otherwise read as AA', () => {
    expect(
      accessibilityLevelFindings({
        airness: { accessibilityTargetSize: 'aaa', accessibilityContrast: 7, accessibilityFocusObscured: 'A' },
      }),
    ).toEqual([
      'airness.accessibilityTargetSize is "aaa"; name "AA", the default, or "AAA"',
      'airness.accessibilityContrast is 7; name "AA", the default, or "AAA"',
      'airness.accessibilityFocusObscured is "A"; name "AA", the default, or "AAA"',
    ])
    expect(
      accessibilityLevelFindings({ airness: { accessibilityTargetSize: 'AA', accessibilityContrast: 'AAA' } }),
    ).toEqual([])
    expect(accessibilityLevelFindings({})).toEqual([])
  })

  it('lets a project lower a ceiling and raise a floor, never the reverse', () => {
    const lowered: Settings = readSettings({
      airness: {
        bundleBudgetBytes: 1024,
        documentBudgetBytes: 2048,
        accessibilityRouteBudget: 10,
        layerAreaBudget: 2,
        layoutMinimumGap: 8,
      },
    })
    expect(lowered).toMatchObject({
      bundleBudgetBytes: 1024,
      documentBudgetBytes: 2048,
      accessibilityRouteBudget: 10,
      layerAreaBudget: 2,
      layoutMinimumGap: 8,
    })
    const raised: Settings = readSettings({
      airness: {
        bundleBudgetBytes: BUNDLE_BUDGET_BYTES * 2,
        documentBudgetBytes: DOCUMENT_BUDGET_BYTES + 1,
        accessibilityRouteBudget: 1e6,
        layerAreaBudget: LAYER_AREA_BUDGET + 1,
        layoutMinimumGap: 1,
      },
    })
    expect(raised).toMatchObject({
      bundleBudgetBytes: BUNDLE_BUDGET_BYTES,
      documentBudgetBytes: DOCUMENT_BUDGET_BYTES,
      accessibilityRouteBudget: ACCESSIBILITY_ROUTE_BUDGET,
      layerAreaBudget: LAYER_AREA_BUDGET,
      layoutMinimumGap: LAYOUT_MINIMUM_GAP,
    })
  })

  it('reads the serve script, the origin, the viewports, the routes and the floor a project declares', () => {
    const settings: Settings = readSettings({
      airness: {
        serve: 'preview',
        serverUrl: 'http://localhost:4173',
        layoutViewports: [
          { width: 768, height: 1024 },
          { width: 0, height: 1 },
        ],
        accessibilitySkipRoutes: [{ pattern: '/drafts', reason: 'unpublished pages' }, '/silent'],
        unprivilegedRoutes: [{ pattern: '/account', reason: 'every account sees its own' }, { pattern: '/silent' }],
        scanExemptions: [{ pattern: 'git-config /docs/config', reason: 'a page of the manual' }, 'generic-env /.env'],
        pureLogicRoots: [{ pattern: 'src/domain/', reason: 'the pricing rules' }],
      },
    })
    expect(settings).toMatchObject({
      serve: 'preview',
      serverUrl: 'http://localhost:4173',
      layoutViewports: [{ width: 768, height: 1024 }],
      accessibilitySkipRoutes: ['/drafts'],
      accessibilityCustomSkipRoutes: ['/drafts'],
      unprivilegedRoutes: ['/account'],
      scanExemptions: ['git-config /docs/config'],
      pureLogicRoots: ['src/domain'],
    })
  })

  it('takes the floor and the skipped routes of a layer package beside the project ones', () => {
    const settings: Settings = readSettings({}, [
      {
        generatedArtefacts: [],
        frameworkGlue: [],
        javascriptRuntimes: [],
        pureLogicRoots: ['src/access'],
        accessibilitySkipRoutes: ['/admin'],
      },
    ])
    expect(settings).toMatchObject({
      pureLogicRoots: ['src/access'],
      accessibilitySkipRoutes: ['/admin'],
      accessibilityCustomSkipRoutes: [],
    })
  })

  it('judges a declared floor by the files below it, and never a route prefix', () => {
    const entries: readonly DeclaredExclusion[] = readSettings({
      airness: {
        pureLogicRoots: [
          { pattern: 'src/domain', reason: 'the pricing rules' },
          { pattern: 'src/gone', reason: 'removed' },
        ],
        accessibilitySkipRoutes: [{ pattern: '/drafts', reason: 'unpublished pages' }],
      },
    }).declaredExclusions
    expect(findUnreachedExclusionsBySetting(entries, ['src/domain/price.ts'])).toEqual([
      'pureLogicRoots entry "src/gone" excludes nothing; it matches no file the gate would have judged, so it ' +
        'records a decision with no effect',
    ])
  })
})

describe('the generated files a project names with their command', () => {
  it('reads the command of each honoured entry, beside the exclusion every entry still is', () => {
    const settings: Settings = readSettings({
      airness: {
        generatedArtefacts: [
          { pattern: 'src/client.ts', reason: 'the API client generator writes it', command: ['node', 'gen.ts'] },
          { pattern: 'src/routes.ts', reason: '', command: ['node', 'routes.ts'] },
          { pattern: 'src/generated/**', reason: 'the schema generator writes it' },
          { pattern: 'src/empty.ts', reason: 'a generator writes it', command: [] },
        ],
      },
    })
    expect(settings.generators).toEqual([{ file: 'src/client.ts', command: ['node', 'gen.ts'] }])
    expect(settings.generatedArtefacts).toEqual(['src/client.ts', 'src/generated/**', 'src/empty.ts'])
  })

  it('refuses a command that is no list of arguments, as it refuses a malformed pretest', () => {
    expect(() =>
      readSettings({
        airness: { generatedArtefacts: [{ pattern: 'src/client.ts', reason: 'generated', command: 'node gen.ts' }] },
      }),
    ).toThrow('airness.generatedArtefacts[].command must be an array of command arguments')
  })
})
