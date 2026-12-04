// Pages the layout rule specs judge: the email confirmation page that escaped every other gate, and two siblings
// stacked one above the other, shared by the specs of the layout rules.
import type { LayoutNode } from '@/browser/layout/layout-snapshot'
import { BODY, GREEN_BORDER, NO_BORDER, nodeOf, RED, rect, TINT } from './layout-fixture.js'

// `<div class="page">` holding a heading, the notice, and `<p class="inline-actions"><a class="button">`.
// The paragraph paints nothing, so the button is the notice's real neighbour. `actionsTop` is where the
// paragraph starts: 100 is flush against the notice, 116 is what a 16px gap on the parent produces.
const verifyHeading: readonly LayoutNode[] = [
  nodeOf({
    index: 1,
    parent: 0,
    label: 'div.page.page-narrow',
    rects: [rect(16, 0, 374, 160)],
  }),
  nodeOf({
    index: 2,
    parent: 1,
    label: 'div.page-heading',
    rects: [rect(16, 0, 374, 40)],
  }),
  nodeOf({
    index: 3,
    parent: 2,
    tag: 'h1',
    label: 'h1 "Email confirmation"',
    rects: [rect(16, 0, 374, 40)],
    textRects: [rect(16, 4, 260, 36)],
  }),
]

const verifyNotice: readonly LayoutNode[] = [
  nodeOf({
    index: 4,
    parent: 1,
    label: 'div.notice.notice-success',
    rects: [rect(16, 56, 374, 100)],
    backgroundColor: TINT,
    borders: {
      top: NO_BORDER,
      right: NO_BORDER,
      bottom: NO_BORDER,
      left: GREEN_BORDER,
    },
  }),
  nodeOf({
    index: 5,
    parent: 4,
    tag: 'p',
    label: 'p "Your email address is confirmed."',
    rects: [rect(32, 66, 358, 90)],
    textRects: [rect(32, 68, 300, 88)],
  }),
]

const verifyActions = (actionsTop: number): readonly LayoutNode[] => [
  nodeOf({
    index: 6,
    parent: 1,
    tag: 'p',
    label: 'p.inline-actions',
    rects: [rect(16, actionsTop, 374, actionsTop + 40)],
  }),
  nodeOf({
    index: 7,
    parent: 6,
    tag: 'a',
    label: 'a.button "Sign in"',
    rects: [rect(16, actionsTop, 100, actionsTop + 40)],
    textRects: [rect(30, actionsTop + 10, 86, actionsTop + 30)],
    backgroundColor: RED,
  }),
]

export const verifyPage = (actionsTop: number): readonly LayoutNode[] => [
  BODY,
  ...verifyHeading,
  ...verifyNotice,
  ...verifyActions(actionsTop),
]

// Two siblings stacked vertically: the first from 0 to 40, the second starting at `secondTop`.
export const stacked = (
  first: Partial<LayoutNode>,
  second: Partial<LayoutNode>,
  secondTop: number = 40,
): readonly LayoutNode[] => [
  BODY,
  nodeOf({ index: 1, parent: 0, rects: [rect(0, 0, 200, 40)], ...first }),
  nodeOf({
    index: 2,
    parent: 0,
    rects: [rect(0, secondTop, 200, secondTop + 40)],
    ...second,
  }),
]
