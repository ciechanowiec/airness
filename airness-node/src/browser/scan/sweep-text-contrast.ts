// The pixel measurement of text whose contrast axe left open (rule `text-contrast`). Every axe run of the sweep hands
// its open contrast results here: each text is marked, the page is shot with the marked text hidden, so the shot
// holds what lies beneath the text, and the policy compares each line of it with the text's colour. The verdicts are
// in `text-contrast-policy`, and the page functions in `text-contrast-page`.
//
// WHERE THE TEXT IS SHOT. A page scan brings each text it has not shot yet into the middle of the viewport and shoots
// again, a few times at most, and puts the scroll back where it was: the window's and that of every box the centring
// moved. A box that hides its overflow is no reader's to scroll, so a centring leaves it where it stood, else a later
// scan of the same page would find text cut off by a box only the check had scrolled. A probe of one control in hover
// or focus never scrolls, because the pointer has to stay on the control: it shoots once, what is in view. A line
// another box covers, wholly or in part, as an open menu's edge covers the top of a label, is not shot, since what the
// shot holds there is that box, and text covered is the concern of `text-overlap`. The line is probed at points across
// it for that. A box that takes no pointer events is not found by probing, so the page is also shot with its text
// shown, just before the shot without it: a stretch of a line where the two match pixel for pixel shows none of the
// text, and is not judged.
import type { Page } from '@playwright/test'
import type { AccessibilityLevel } from '#src/accessibility-levels'
import { type TargetFacts, targetFacts } from '#src/browser/layout/layout'
import { subjectText } from '#src/browser/layout/layout-names'
import { adoptStyle } from '#src/browser/layout/page-style'
import type { UndecidedContrast } from './a11y-incomplete.js'
import { type BrowserFinding, type FindingPlace, findingAt } from './browser-findings.js'
import type { FocusRegion } from './focus-reach.js'
import { type ShotRegion, shotRegions } from './region-pixels.js'
import { sweepScreenshot } from './sweep-screenshot.js'
import {
  type BlockDrawing,
  type BlockRead,
  centreBlockInPage,
  coloursInPage,
  drawingInPage,
  hitsInPage,
  type LineBox,
  type LineHit,
  type LineProbe,
  type LineReading,
  linesInPage,
  type MarkedBlock,
  markBlocksInPage,
  restoreScrollInPage,
  scrollPositionInPage,
  toggleHiddenInPage,
  unmarkInPage,
} from './text-contrast-page.js'
import {
  type JudgedLine,
  type LineVerdict,
  lineProbePoints,
  requiredRatio,
  TEXT_CONTRAST_RULE,
  type TextColour,
  textContrastMessage,
  unjudgedReason,
  worstLine,
} from './text-contrast-policy.js'

/** The attribute naming, for one measurement, each block of text by its index. */
const BLOCK_ATTRIBUTE: string = 'data-airness-contrast'

/** The attribute that hides the text of a marked block, through the stylesheet below. */
const HIDDEN_ATTRIBUTE: string = 'data-airness-contrast-hidden'

/** The attribute keeping, on each box a centring scrolled, where the box stood before, until the page is put back. */
const KEPT_SCROLL_ATTRIBUTE: string = 'data-airness-contrast-scroll'

// The text and every mark drawn in its colour turn transparent, so the shot holds what lies beneath the glyphs. Nothing
// moves: colour lays nothing out. No marked text eases between colours while it is measured, hidden or not: a text
// that eased back in from transparent after one shot would be read nearly transparent by the next, and a hover that
// had not finished easing would be read halfway. Cancelling a running transition puts the colour at its end.
const HIDING_STYLE: string =
  `[${BLOCK_ATTRIBUTE}], [${BLOCK_ATTRIBUTE}] * { transition: none !important; } ` +
  `[${HIDDEN_ATTRIBUTE}], [${HIDDEN_ATTRIBUTE}] * { color: transparent !important; ` +
  '-webkit-text-fill-color: transparent !important; text-decoration-color: transparent !important; ' +
  'caret-color: transparent !important; }'

// A page with a gradient behind every heading reports its first few dozen; the rest add nothing an agent repairing the
// first would not find, and each shot costs a screenshot.
const MAX_BLOCKS: number = 40
const MAX_SHOTS: number = 8

const SHOT: { readonly animations: 'disabled'; readonly caret: 'hide' } = {
  animations: 'disabled',
  caret: 'hide',
}

/** What the shots measured of each line, by its key, and the blocks with a line over a canvas or a video. */
interface Measured {
  readonly lines: ReadonlyMap<string, JudgedLine>
  readonly overMedia: ReadonlySet<number>
  /** The keys of the lines shot, or found covered where they lay in view. */
  readonly settled: ReadonlySet<string>
  /** The blocks already brought to the middle of the viewport. */
  readonly centred: ReadonlySet<number>
  /** How many shots were taken. */
  readonly shots: number
}

const NOTHING_MEASURED: Measured = {
  lines: new Map<string, JudgedLine>(),
  overMedia: new Set<number>(),
  settled: new Set<string>(),
  centred: new Set<number>(),
  shots: 0,
}

/** How one measurement goes: the level text is held to, and whether it may scroll the page. */
interface Measurement {
  readonly level: AccessibilityLevel
  readonly mayScroll: boolean
}

/** The blocks a measurement judges, and how. */
interface MeasuredBlocks {
  readonly blocks: readonly MarkedBlock[]
  readonly measurement: Measurement
}

/** The size of the viewport, in CSS pixels. */
interface ViewportSize {
  readonly width: number
  readonly height: number
}

// The bytes of a colour's alpha at full opacity.
const OPAQUE_BYTE: number = 255

// How far, in CSS pixels, a line may reach past an edge of the viewport and still count as shot whole: rounding.
const EDGE_TOLERANCE: number = 1

const isInView = (box: LineBox, viewport: ViewportSize): boolean =>
  box.left >= -EDGE_TOLERANCE &&
  box.top >= -EDGE_TOLERANCE &&
  box.right <= viewport.width + EDGE_TOLERANCE &&
  box.bottom <= viewport.height + EDGE_TOLERANCE

const regionOf = (box: LineBox, viewport: ViewportSize): FocusRegion => {
  const left: number = Math.max(0, box.left)
  const top: number = Math.max(0, box.top)
  return {
    x: left,
    y: top,
    width: Math.min(viewport.width, box.right) - left,
    height: Math.min(viewport.height, box.bottom) - top,
  }
}

const colourOf = (bytes: readonly number[] | undefined, opacity: number): TextColour => {
  const [red = 0, green = 0, blue = 0, alpha = 0] = bytes ?? []
  return { red, green, blue, alpha: (alpha / OPAQUE_BYTE) * opacity }
}

const judgedLines = async (
  page: Page,
  lines: readonly LineReading[],
  shots: {
    readonly beneath: readonly ShotRegion[]
    readonly shown: readonly ShotRegion[]
  },
  level: AccessibilityLevel,
): Promise<ReadonlyMap<string, JudgedLine>> => {
  const fills: readonly string[] = [...new Set<string>(lines.map((line: LineReading): string => line.fill))]
  const resolved: readonly (readonly number[])[] = await page.evaluate(coloursInPage, fills)
  return new Map<string, JudgedLine>(
    lines.flatMap((line: LineReading, index: number): readonly (readonly [string, JudgedLine])[] => {
      const region: ShotRegion | undefined = shots.beneath[index]
      const ink: ShotRegion | undefined = shots.shown[index]
      const colour: TextColour = colourOf(resolved[fills.indexOf(line.fill)], line.opacity)
      const required: number = requiredRatio(line.fontSize, line.fontWeight, level)
      return region === undefined
        ? []
        : [
            [
              line.key,
              {
                shot: region,
                ...(ink !== undefined && { ink }),
                colour,
                required,
              },
            ],
          ]
    }),
  )
}

const shootLines = async (
  page: Page,
  shooting: {
    readonly blocks: readonly number[]
    readonly viewport: ViewportSize
  },
  lines: readonly LineReading[],
  level: AccessibilityLevel,
): Promise<ReadonlyMap<string, JudgedLine>> => {
  if (lines.length === 0) {
    return new Map<string, JudgedLine>()
  }
  const shown: Uint8Array = await sweepScreenshot(page, SHOT)
  await page.evaluate(toggleHiddenInPage, [BLOCK_ATTRIBUTE, HIDDEN_ATTRIBUTE, shooting.blocks, true] as const)
  const beneath: Uint8Array = await sweepScreenshot(page, SHOT)
  await page.evaluate(toggleHiddenInPage, [BLOCK_ATTRIBUTE, HIDDEN_ATTRIBUTE, shooting.blocks, false] as const)
  const boxes: readonly FocusRegion[] = lines.map(
    (line: LineReading): FocusRegion => regionOf(line.box, shooting.viewport),
  )
  return await judgedLines(
    page,
    lines,
    {
      beneath: await shotRegions(page, beneath, boxes, shooting.viewport.width),
      shown: await shotRegions(page, shown, boxes, shooting.viewport.width),
    },
    level,
  )
}

/** The lines a round finds in view, and which of them a box covers or a canvas or a video lies beneath. */
interface RoundReading {
  readonly lines: readonly LineReading[]
  readonly inView: readonly LineReading[]
  readonly hits: readonly LineHit[]
}

const readRound = async (page: Page, blocks: readonly MarkedBlock[], viewport: ViewportSize): Promise<RoundReading> => {
  const lines: readonly LineReading[] = await page.evaluate(linesInPage, [
    BLOCK_ATTRIBUTE,
    blocks.map((block: MarkedBlock): BlockRead => [block.index, block.isGrouped]),
  ] as const)
  const inView: readonly LineReading[] = lines.filter((line: LineReading): boolean => isInView(line.box, viewport))
  const hits: readonly LineHit[] = await page.evaluate(hitsInPage, [
    BLOCK_ATTRIBUTE,
    inView.map(
      (line: LineReading): LineProbe => ({
        block: line.block,
        points: lineProbePoints(line.box),
      }),
    ),
  ] as const)
  return { lines, inView, hits }
}

// One round: every uncovered line in view not yet settled is shot at once; then, where the page may scroll, the first
// block with a line still unseen is brought to the middle of the viewport for the next round. A block brought there
// once is not brought again, so a block taller than the viewport is judged by the lines one view of it holds.
const measureRounds = async (
  page: Page,
  judged: MeasuredBlocks & { readonly viewport: ViewportSize },
  measured: Measured,
): Promise<Measured> => {
  const reading: RoundReading = await readRound(page, judged.blocks, judged.viewport)
  const fresh: readonly LineReading[] = reading.inView.filter(
    (line: LineReading, index: number): boolean =>
      reading.hits[index]?.isUncovered === true && !measured.settled.has(line.key),
  )
  const shot: ReadonlyMap<string, JudgedLine> = await shootLines(
    page,
    {
      blocks: judged.blocks.map((block: MarkedBlock): number => block.index),
      viewport: judged.viewport,
    },
    fresh,
    judged.measurement.level,
  )
  const next: Measured = {
    lines: new Map<string, JudgedLine>([...measured.lines, ...shot]),
    overMedia: new Set<number>([
      ...measured.overMedia,
      ...reading.inView.flatMap((line: LineReading, index: number): readonly number[] =>
        reading.hits[index]?.isOverMedia === true ? [line.block] : [],
      ),
    ]),
    settled: new Set<string>([...measured.settled, ...reading.inView.map((line: LineReading): string => line.key)]),
    centred: measured.centred,
    shots: measured.shots + (fresh.length > 0 ? 1 : 0),
  }
  const unseen: LineReading | undefined = reading.lines.find(
    (line: LineReading): boolean => !(next.settled.has(line.key) || next.centred.has(line.block)),
  )
  const isDone: boolean = next.shots >= MAX_SHOTS || !judged.measurement.mayScroll
  if (isDone || unseen === undefined) {
    return next
  }
  await page.evaluate(centreBlockInPage, [BLOCK_ATTRIBUTE, unseen.block, KEPT_SCROLL_ATTRIBUTE] as const)
  return await measureRounds(page, judged, {
    ...next,
    centred: new Set<number>([...next.centred, unseen.block]),
  })
}

const blockFinding = async (
  page: Page,
  place: FindingPlace,
  judged: {
    readonly block: MarkedBlock
    readonly drawing: BlockDrawing | undefined
  },
  measured: Measured,
): Promise<readonly BrowserFinding[]> => {
  const {
    block,
    drawing,
  }: {
    readonly block: MarkedBlock
    readonly drawing: BlockDrawing | undefined
  } = judged
  const skipped: string | undefined =
    drawing === undefined
      ? 'it was not read'
      : unjudgedReason({
          ...drawing,
          isOverMedia: measured.overMedia.has(block.index),
        })
  const lines: readonly JudgedLine[] = [...measured.lines]
    .filter(([key]: readonly [string, JudgedLine]): boolean => key.startsWith(`${String(block.index)}:`))
    .map(([, line]: readonly [string, JudgedLine]): JudgedLine => line)
  const verdict: LineVerdict | undefined = skipped === undefined ? worstLine(lines) : undefined
  if (verdict === undefined) {
    return []
  }
  const facts: TargetFacts | undefined = await targetFacts(page, `[${BLOCK_ATTRIBUTE}="${String(block.index)}"]`)
  const message: string | undefined = textContrastMessage(
    facts?.label ?? 'text',
    verdict.measured,
    verdict.required,
    block.reason,
  )
  return message === undefined
    ? []
    : [
        {
          ...findingAt(place, TEXT_CONTRAST_RULE, message),
          ...(facts !== undefined && { subjects: [subjectText(facts)] }),
        },
      ]
}

const measureBlocks = async (
  page: Page,
  place: FindingPlace,
  blocks: readonly MarkedBlock[],
  measurement: Measurement,
): Promise<readonly BrowserFinding[]> => {
  const viewport: ViewportSize | null = page.viewportSize()
  if (viewport === null || blocks.length === 0) {
    return []
  }
  const drawings: readonly BlockDrawing[] = await page.evaluate(drawingInPage, [
    BLOCK_ATTRIBUTE,
    blocks.map((block: MarkedBlock): BlockRead => [block.index, block.isGrouped]),
  ] as const)
  await adoptStyle(page, HIDING_STYLE)
  const measured: Measured = await measureRounds(page, { blocks, measurement, viewport }, NOTHING_MEASURED)
  const findings: readonly (readonly BrowserFinding[])[] = await Promise.all(
    blocks.map(
      async (block: MarkedBlock, index: number): Promise<readonly BrowserFinding[]> =>
        await blockFinding(page, place, { block, drawing: drawings[index] }, measured),
    ),
  )
  return findings.flat()
}

/**
 * Judge on the pixels beneath it every text whose contrast axe left open for a reason pixels can decide. The page is
 * left with no mark of the check and, where it was scrolled, scrolled back.
 * @param page the page axe ran in, as axe left it.
 * @param place where findings are made.
 * @param undecided the texts axe left open.
 * @param measurement the level text is held to, and whether the page may be scrolled to bring a text into view.
 * @returns one finding per block of text that contrasts too little.
 */
export const undecidedContrastFindings = async (
  page: Page,
  place: FindingPlace,
  undecided: readonly UndecidedContrast[],
  measurement: Measurement,
): Promise<readonly BrowserFinding[]> => {
  if (undecided.length === 0) {
    return []
  }
  const start: readonly [number, number] = await page.evaluate(scrollPositionInPage)
  try {
    const blocks: readonly MarkedBlock[] = await page.evaluate(markBlocksInPage, [
      undecided,
      BLOCK_ATTRIBUTE,
      MAX_BLOCKS,
    ] as const)
    return await measureBlocks(page, place, blocks, measurement)
  } finally {
    await page.evaluate(unmarkInPage, [BLOCK_ATTRIBUTE, HIDDEN_ATTRIBUTE])
    if (measurement.mayScroll) {
      await page.evaluate(restoreScrollInPage, [...start, KEPT_SCROLL_ATTRIBUTE] as const)
    }
  }
}
