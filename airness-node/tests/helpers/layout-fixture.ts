// The page a layout spec judges, built from the numbers a real page produces: whole CSS pixels and
// computed style strings. Shared by the specs of the layout rules, so each states only its own cases.

import { type JudgedPage, judgeLayout, LAYOUT_RULES } from '@/browser/layout/layout-defects'
import type { FlowStyle, LayoutBorder, LayoutNode, LayoutRect, LayoutSnapshot } from '@/browser/layout/layout-snapshot'
import {
  type CandidateFinding,
  type DeclaredExemption,
  staleExemptions,
  type UsedExemption,
} from '@/browser/scan/browser-exemptions'
import { type BrowserFinding, findingLine, type Viewport } from '@/browser/scan/browser-findings'
import { LAYOUT_MINIMUM_GAP } from '@/settings'

export const TRANSPARENT: string = 'rgba(0, 0, 0, 0)'
export const WHITE: string = 'rgb(255, 255, 255)'
export const TINT: string = 'rgb(236, 253, 245)'
export const RED: string = 'rgb(220, 38, 38)'

export const NO_BORDER: LayoutBorder = {
  width: 0,
  style: 'none',
  color: 'rgb(0, 0, 0)',
}
export const GREEN_BORDER: LayoutBorder = {
  width: 4,
  style: 'solid',
  color: 'rgb(22, 163, 74)',
}

export const rect = (left: number, top: number, right: number, bottom: number): LayoutRect => ({
  left,
  top,
  right,
  bottom,
})

// What a measured element reports of its flow when nothing in it is reordered: a left-to-right block.
export const FLOW: FlowStyle = {
  order: '0',
  flexDirection: 'row',
  flexWrap: 'nowrap',
  gridAutoFlow: 'row',
  gridLines: ['auto', 'auto', 'auto', 'auto'],
  direction: 'ltr',
  writingMode: 'horizontal-tb',
}

const NO_BORDERS: LayoutNode['borders'] = { top: NO_BORDER, right: NO_BORDER, bottom: NO_BORDER, left: NO_BORDER }

const UNSCROLLED: Pick<LayoutNode, 'clientHeight' | 'clientWidth' | 'scrollHeight' | 'scrollWidth'> = {
  scrollWidth: 0,
  clientWidth: 0,
  scrollHeight: 0,
  clientHeight: 0,
}

// A box that draws nothing of its own.
const UNPAINTED: Pick<
  LayoutNode,
  'backdropFilter' | 'backgroundColor' | 'backgroundImage' | 'borders' | 'boxShadow' | 'isBackgroundClippedToText'
> = {
  backgroundColor: TRANSPARENT,
  backgroundImage: 'none',
  backdropFilter: 'none',
  isBackgroundClippedToText: false,
  boxShadow: 'none',
  borders: NO_BORDERS,
}

export const nodeOf = (fields: Partial<LayoutNode> & Pick<LayoutNode, 'index' | 'parent'>): LayoutNode => ({
  label: `div#n${String(fields.index)}`,
  tag: 'div',
  rects: [],
  textRects: [],
  words: [],
  ownTexts: [],
  splitWords: [],
  lineHeight: 0,
  text: '',
  display: 'block',
  visibility: 'visible',
  opacity: 1,
  position: 'static',
  zIndex: 'auto',
  transform: 'none',
  rotate: 'none',
  ...UNPAINTED,
  insets: { top: undefined, right: undefined, bottom: undefined, left: undefined },
  stuckOffset: { x: 0, y: 0 },
  corners: { topLeft: 0, topRight: 0, bottomRight: 0, bottomLeft: 0 },
  isTableCell: false,
  control: undefined,
  field: undefined,
  isAriaHidden: false,
  isClipped: false,
  overflowX: 'visible',
  overflowY: 'visible',
  textOverflow: 'clip',
  lineClamp: 'none',
  ...UNSCROLLED,
  title: '',
  ariaLabel: '',
  exemption: undefined,
  exemptionReason: '',
  fontSize: 16,
  fontFamily: 'sans-serif',
  textAlign: 'start',
  textAlignLast: 'auto',
  textTransform: 'none',
  whiteSpace: 'normal',
  // The wrap a page that passes `text-wrap` sets, so a spec about another rule meets no finding of it.
  textWrapStyle: 'pretty',
  media: undefined,
  flow: FLOW,
  ...fields,
})

const PHONE: Viewport = { width: 390, height: 844 }

export const snapshotOf = (nodes: readonly LayoutNode[], viewport: Viewport = PHONE): LayoutSnapshot => ({
  route: '/en/account/verify',
  viewportWidth: viewport.width,
  viewportHeight: viewport.height,
  scrollWidth: viewport.width,
  scrollHeight: viewport.height,
  scrollX: 0,
  scrollY: 0,
  rootBackground: WHITE,
  rootOverflowX: 'visible',
  nodes,
  fontFaces: [],
  digitCells: [],
  design: { entries: [], links: [], ground: undefined, colorScheme: 'normal', lazyLargest: -1 },
})

// The engine and state every layout spec measures a page in.
const ENGINE: string = 'chromium'
const STATE: string = 'resting'

// The rules an element can be exempted from, in the order a malformed exemption lists them.
export const EXEMPTIBLE_RULES: readonly string[] = [
  'attached',
  'overflow',
  'text-overlap',
  'clipped-text',
  'offscreen-text',
  'obscured',
  'focus-obscured',
  'text-spacing',
  'text-resize',
  'small-text',
  'placeholder-text',
  'image-load',
  'image-distorted',
  'image-upscaled',
  'image-oversized',
  'image-sizes',
  'image-heavy',
  'media-space',
  'text-justified',
  'line-length',
  'text-wrap',
  'word-broken',
  'leading-break',
  'reading-order',
  'sticky-see-through',
  'cell-overflow',
  'control-level',
  'rounded-edge',
  'uppercase-text',
  'autofill-missing',
  'digits-misaligned',
  'field-label',
  'placeholder-contrast',
  'dead-link',
  'image-lazy',
  'emoji-icon',
  'line-cramped',
  'heading-detached',
  'pill-wrapped',
  'focus-forced-colors',
  'section-obscured',
  'dialog-scroll-through',
  'hover-shift',
  'hover-dismissible',
  'change-navigates',
  'title-stale',
  'class-silenced',
  'unrevealed-content',
  'focus-visible',
  'focus-contrast',
  'focus-order',
  'disclosure-keyboard',
  'pointer-only',
  'paste-blocked',
  'reduced-motion',
  'dialog-keyboard',
  'composite-keyboard',
  'aria-state',
  'aria-current',
  'graphic-contrast',
  'tap-ignored',
  'field-zoom',
  'select-clipped',
  'filter-in-motion',
  'text-resampled',
]

/**
 * Every layout defect on one page, across the viewports it was measured at, as report lines: each viewport
 * judged by the geometry rules as the scan judges it, then every exemption that excused nothing at any of them.
 * @param snapshots the same page measured at each viewport.
 * @param minimumGap the smallest gap, in CSS pixels, between a boxed element and its sibling.
 * @returns one line per defect, without duplicates, in the order the viewports were measured.
 */
export const layoutDefectsOf = (snapshots: readonly LayoutSnapshot[], minimumGap: number): readonly string[] => {
  const judged: readonly JudgedPage[] = snapshots.map(
    (snapshot: LayoutSnapshot): JudgedPage =>
      judgeLayout(
        snapshot,
        {
          location: snapshot.route,
          state: STATE,
          engine: ENGINE,
          viewport: { width: snapshot.viewportWidth, height: snapshot.viewportHeight },
        },
        { minimumGap },
      ),
  )
  const stale: readonly BrowserFinding[] = staleExemptions(
    judged.flatMap((page: JudgedPage): readonly DeclaredExemption[] => page.declared),
    judged.flatMap((page: JudgedPage): readonly UsedExemption[] => page.used),
    LAYOUT_RULES,
    ENGINE,
  )
  return [
    ...new Set<string>(
      [...judged.flatMap((page: JudgedPage): readonly BrowserFinding[] => page.findings), ...stale].map(
        // Without the name and the box of each element, which say nothing of the rule a spec judges.
        (finding: BrowserFinding): string => findingLine({ ...finding, subjects: [] }),
      ),
    ),
  ]
}

export const defectsOf = (nodes: readonly LayoutNode[], minimumGap: number = LAYOUT_MINIMUM_GAP): readonly string[] =>
  layoutDefectsOf([snapshotOf(nodes)], minimumGap)

// Tall enough for every page the specs build; only its width, the phone's, decides anything.
const BODY_HEIGHT: number = 300

export const BODY: LayoutNode = nodeOf({
  index: 0,
  parent: -1,
  tag: 'body',
  rects: [rect(0, 0, PHONE.width, BODY_HEIGHT)],
})

export const messages = (candidates: readonly CandidateFinding[]): readonly string[] =>
  candidates.map((candidate: CandidateFinding): string => `${candidate.rule}: ${candidate.message}`)
