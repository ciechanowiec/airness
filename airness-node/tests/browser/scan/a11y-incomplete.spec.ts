import { describe, expect, it } from 'vitest'
import { findDefiniteIncomplete, undecidedContrastNodes } from '@/browser/scan/a11y-incomplete.js'

// Captured from a real page, not invented: a skip link drawn in its own background colour, scanned
// with withRules(['color-contrast']). axe filed it under `incomplete` with zero violations, which is
// the whole defect this module answers.
const equalRatioResult = (target: string): unknown => ({
  id: 'color-contrast',
  impact: 'serious',
  nodes: [
    {
      target: [target],
      html: `<a class="skip-link" href="#main-content">Skip to main content</a>`,
      any: [
        {
          id: 'color-contrast',
          message: 'Element has a 1:1 contrast ratio with the background',
          data: {
            fgColor: '#f0c877',
            bgColor: '#f0c877',
            contrastRatio: 1,
            messageKey: 'equalRatio',
            expectedContrastRatio: '4.5:1',
          },
        },
      ],
    },
  ],
})

// The case the narrow list exists to let through: axe cannot measure text over a photograph and says
// so. A project is entitled to that judgement, and a pinned rule that failed it would be unfixable.
const backgroundImageResult = (): unknown => ({
  id: 'color-contrast',
  nodes: [
    {
      target: ['.hero h1'],
      any: [
        {
          id: 'color-contrast',
          message: "Element's background color could not be determined due to a background image",
          data: { messageKey: 'bgImage', contrastRatio: 0 },
        },
      ],
    },
  ],
})

describe('findDefiniteIncomplete', () => {
  it('reports an exactly equal foreground and background', () => {
    const findings: readonly string[] = findDefiniteIncomplete([equalRatioResult('.skip-link')])
    expect(findings).toHaveLength(1)
    expect(findings[0]).toBe('color-contrast on .skip-link: Element has a 1:1 contrast ratio with the background')
  })

  it('stays silent on an incomplete axe genuinely could not decide', () => {
    expect(findDefiniteIncomplete([backgroundImageResult()])).toEqual([])
  })

  it('reports only the definite entry when both are present', () => {
    const findings: readonly string[] = findDefiniteIncomplete([
      backgroundImageResult(),
      equalRatioResult('.site-footer a'),
    ])
    expect(findings).toEqual(['color-contrast on .site-footer a: Element has a 1:1 contrast ratio with the background'])
  })

  it('reads a check filed under all or none, not only under any', () => {
    const underAll: unknown = {
      id: 'color-contrast',
      nodes: [
        {
          target: ['button'],
          all: [
            {
              message: 'Element has a 1:1 contrast ratio with the background',
              data: { messageKey: 'equalRatio' },
            },
          ],
        },
      ],
    }
    expect(findDefiniteIncomplete([underAll])).toHaveLength(1)
  })

  it('names a nested target through every frame that reaches it', () => {
    const nested: unknown = {
      id: 'color-contrast',
      nodes: [
        {
          target: ['#preview', '.skip-link'],
          any: [{ message: 'm', data: { messageKey: 'equalRatio' } }],
        },
      ],
    }
    expect(findDefiniteIncomplete([nested])[0]).toBe('color-contrast on #preview >>> .skip-link: m')
  })
})

// A color-contrast result whose one node axe could not decide for the reason `messageKey` names.
const resultWithKey = (messageKey: string): unknown => ({
  id: 'color-contrast',
  nodes: [{ target: [messageKey], any: [{ message: 'm', data: { messageKey } }] }],
})

// The shapes axe can hand back that are not findings: an empty run, a result with no nodes, a check
// with no data. Each returned an empty list already; they are asserted so a future reader of the walk
// can change it without having to rediscover which absences are legal.
describe('findDefiniteIncomplete on incomplete input', () => {
  it('returns nothing for an empty or malformed bucket', () => {
    expect(findDefiniteIncomplete([])).toEqual([])
    expect(findDefiniteIncomplete(undefined)).toEqual([])
    expect(findDefiniteIncomplete([{ id: 'color-contrast' }])).toEqual([])
    expect(findDefiniteIncomplete([{ nodes: [{ any: [{}] }] }])).toEqual([])
  })

  it('says so when axe reported no message for a definite finding', () => {
    const noMessage: unknown = {
      id: 'color-contrast',
      nodes: [{ target: ['a'], any: [{ data: { messageKey: 'equalRatio' } }] }],
    }
    expect(findDefiniteIncomplete([noMessage])[0]).toBe('color-contrast on a: axe reported no message')
  })

  it('names an element it cannot identify rather than reporting an empty target', () => {
    const noTarget: unknown = {
      id: 'color-contrast',
      nodes: [{ target: [], any: [{ message: 'm', data: { messageKey: 'equalRatio' } }] }],
    }
    expect(findDefiniteIncomplete([noTarget])[0]).toBe('color-contrast on (unknown element): m')
  })

  it('enforces equalRatio and nothing wider', () => {
    // The other reasons axe's color-contrast check files a node as incomplete. Each is a question a
    // project may answer, so none of them may become a finding.
    const undecidedKeys: readonly string[] = [
      'bgImage',
      'bgGradient',
      'imgNode',
      'bgOverlap',
      'fgAlpha',
      'elmPartiallyObscured',
      'elmPartiallyObscuring',
      'outsideViewport',
      'nonBmp',
      'pseudoContent',
      'shortTextContent',
      'nonTextContent',
    ]
    expect(
      findDefiniteIncomplete(['equalRatio', ...undecidedKeys].map((key: string): unknown => resultWithKey(key))),
    ).toEqual(['color-contrast on equalRatio: m'])
  })
})

// Shaped as axe 4.14 files it: the rule reports no violation at all, only the links sharing one name
// that lead to different addresses, each with no message key. The message is axe's own.
const ambiguousLinksResult = (targets: readonly string[]): unknown => ({
  id: 'identical-links-same-purpose',
  impact: 'minor',
  nodes: targets.map((target: string): unknown => ({
    target: [target],
    any: [
      {
        id: 'identical-links-same-purpose',
        message: 'Check that links have the same purpose, or are intentionally ambiguous.',
        data: { name: 'read more', urlProps: { pathname: `/${target}` } },
      },
    ],
  })),
})

describe('findDefiniteIncomplete on links sharing one name', () => {
  it('reports every link that shares its name with a link to another address', () => {
    expect(findDefiniteIncomplete([ambiguousLinksResult(['a.first', 'a.second'])])).toEqual([
      'identical-links-same-purpose on a.first: Check that links have the same purpose, or are intentionally ambiguous.',
      'identical-links-same-purpose on a.second: Check that links have the same purpose, or are intentionally ambiguous.',
    ])
  })

  it('reports the check whichever key axe filed it under', () => {
    const underNone: unknown = {
      id: 'identical-links-same-purpose',
      nodes: [{ target: ['a'], none: [{ message: 'm', data: { name: 'more' } }] }],
    }
    expect(findDefiniteIncomplete([underNone])).toEqual(['identical-links-same-purpose on a: m'])
  })

  it('leaves another rule without a definite key undecided beside it', () => {
    expect(
      findDefiniteIncomplete([resultWithKey('bgImage'), ambiguousLinksResult(['a.only'])]).map(
        (finding: string): string => finding.split(':', 1)[0] ?? '',
      ),
    ).toEqual(['identical-links-same-purpose on a.only'])
  })
})

// One open contrast node per reason, as axe files it: the reason is the check's `data.messageKey`.
const openContrast = (rule: string, entries: readonly (readonly [unknown, string])[]): unknown => ({
  id: rule,
  nodes: entries.map(([target, messageKey]: readonly [unknown, string]) => ({
    target,
    any: [{ id: 'color-contrast', message: 'axe could not decide', data: { messageKey } }],
  })),
})

describe('undecidedContrastNodes', () => {
  it('keeps every text whose ground or length the pixels can decide', () => {
    const keys: readonly string[] = [
      'bgImage',
      'bgGradient',
      'imgNode',
      'bgOverlap',
      'elmPartiallyObscuring',
      'outsideViewport',
      'pseudoContent',
      'shortTextContent',
    ]
    expect(
      undecidedContrastNodes([
        openContrast(
          'color-contrast',
          keys.map((key: string): readonly [unknown, string] => [[`.${key}`], key]),
        ),
      ]).map((entry) => entry.reason),
    ).toEqual(keys)
  })

  it('leaves icons, shadows, unparsed colours, empty fields and covered text open', () => {
    expect(
      undecidedContrastNodes([
        openContrast('color-contrast', [
          [['.icon'], 'nonBmp'],
          [['.shadow'], 'complexTextShadows'],
          [['.halo'], 'fgOnShadowColor'],
          [['.glow'], 'shadowOnBgColor'],
          [['.odd'], 'colorParse'],
          [['.field'], 'emptyValue'],
          [['.covered'], 'elmPartiallyObscured'],
          [['.same'], 'equalRatio'],
        ]),
      ]),
    ).toEqual([])
  })

  it('names a text both contrast rules left open once, and reads no other rule', () => {
    expect(
      undecidedContrastNodes([
        openContrast('color-contrast', [[['.hero p'], 'bgGradient']]),
        openContrast('color-contrast-enhanced', [[['.hero p'], 'bgGradient']]),
        openContrast('link-in-text-block', [[['.link'], 'bgImage']]),
      ]),
    ).toEqual([{ target: '.hero p', reason: 'bgGradient' }])
  })

  it('passes over a text in a frame or a shadow root, and input that is not a result list', () => {
    expect([
      undecidedContrastNodes([openContrast('color-contrast', [[['iframe', 'p'], 'bgImage']])]),
      undecidedContrastNodes([openContrast('color-contrast', [['p', 'bgImage']])]),
      undecidedContrastNodes({}),
    ]).toEqual([[], [], []])
  })
})
