import { describe, expect, it } from 'vitest'
import { controlOf, findUnlevelControls } from '@/browser/layout/layout-controls'
import type { PageElement } from '@/browser/layout/layout-page'
import type { LayoutBorder, LayoutNode, LayoutRect, LayoutSnapshot } from '@/browser/layout/layout-snapshot'
import type { CandidateFinding } from '@/browser/scan/browser-exemptions'
import { restingCandidates } from '@/browser/scan/browser-rules'
import { BODY, nodeOf, rect, snapshotOf, WHITE } from '../../helpers/layout-fixture.js'

const HAIRLINE: LayoutBorder = { width: 1, style: 'solid', color: 'rgb(211, 208, 199)' }
const FRAMED: Pick<LayoutNode, 'backgroundColor' | 'borders'> = {
  backgroundColor: WHITE,
  borders: { top: HAIRLINE, right: HAIRLINE, bottom: HAIRLINE, left: HAIRLINE },
}
const FILLED: Pick<LayoutNode, 'backgroundColor'> = { backgroundColor: 'rgb(67, 56, 202)' }

// A form row on a tinted ground: a framed field and a filled button, each with the given rect.
const row = (field: LayoutRect, button: LayoutRect, fields: Partial<LayoutNode> = {}): LayoutSnapshot =>
  snapshotOf([
    { ...BODY, backgroundColor: 'rgb(242, 240, 236)' },
    nodeOf({ index: 1, parent: 0, tag: 'form', rects: [rect(0, 0, 390, 100)] }),
    nodeOf({ index: 2, parent: 1, tag: 'input', label: 'input#q', control: 'field', rects: [field], ...FRAMED }),
    nodeOf({
      index: 3,
      parent: 1,
      tag: 'button',
      label: 'button.btn "Search"',
      control: 'button',
      rects: [button],
      ...FILLED,
      ...fields,
    }),
  ])

const shown = (snapshot: LayoutSnapshot): readonly string[] =>
  findUnlevelControls(snapshot).map((candidate: CandidateFinding): string => candidate.message)

describe('a button level with the field beside it', () => {
  it('reports a button the padding under a fieldset set 4px lower than the box', () => {
    expect(shown(row(rect(0, 20, 250, 60), rect(266, 24, 340, 64)))).toEqual([
      'button not level with the field beside it (top 4px lower, bottom 4px lower): ' +
        'button.btn "Search"  <->  input#q',
    ])
  })

  it('reports a small button whose edges and middle all miss the box', () => {
    expect(shown(row(rect(0, 20, 250, 60), rect(266, 32, 340, 64)))).toEqual([
      'button not level with the field beside it (top 12px lower, bottom 4px lower): ' +
        'button.btn "Search"  <->  input#q',
    ])
  })

  it('reports a button a fixed margin set higher than the box on its left', () => {
    expect(shown(row(rect(80, 26, 300, 66), rect(10, 20, 70, 60)))).toEqual([
      'button not level with the field beside it (top 6px higher, bottom 6px higher): ' +
        'button.btn "Search"  <->  input#q',
    ])
  })

  it.each([
    ['level tops and bottoms', rect(266, 20, 340, 60)],
    ['a difference of one pixel', rect(266, 21, 340, 61)],
    ['a smaller button centred on the box', rect(266, 24, 340, 56)],
    ['a button level with the foot of a taller box', rect(266, 100, 340, 140)],
  ])('passes %s', (_: string, button: LayoutRect) => {
    const field: LayoutRect = rect(0, 20, 250, button.bottom === 140 ? 140 : 60)
    expect(shown(row(field, button))).toEqual([])
  })

  it('passes a button on another line, or farther than 48px from the field', () => {
    expect(shown(row(rect(0, 20, 250, 60), rect(0, 70, 74, 110)))).toEqual([])
    expect(shown(row(rect(0, 20, 250, 60), rect(300, 24, 374, 64)))).toEqual([])
  })

  it('passes a button laid inside the box of the field it belongs to', () => {
    expect(shown(row(rect(0, 20, 250, 60), rect(210, 24, 246, 56)))).toEqual([])
  })

  // A delete confirmation, as the Spring Boot starter's: the open dialog's "Keep it" stands over the page, 11px
  // above the status select of the form beneath it.
  const confirmation = (isFieldInDialog: boolean): LayoutSnapshot =>
    snapshotOf([
      BODY,
      nodeOf({ index: 1, parent: 0, tag: 'form', rects: [rect(0, 0, 390, 100)] }),
      nodeOf({ index: 2, parent: 0, tag: 'dialog', rects: [rect(0, 0, 390, 100)], backgroundColor: WHITE }),
      nodeOf({
        index: 3,
        parent: isFieldInDialog ? 2 : 1,
        tag: 'select',
        label: 'select#status',
        control: 'field',
        rects: [rect(0, 20, 250, 60)],
        ...FRAMED,
      }),
      nodeOf({
        index: 4,
        parent: 2,
        tag: 'button',
        label: 'button.btn "Keep it"',
        control: 'button',
        rects: [rect(266, 9, 340, 49)],
        ...FILLED,
      }),
    ])

  it('passes a button of an open dialog beside a field of the page beneath it', () => {
    expect(shown(confirmation(false))).toEqual([])
  })

  it('reports a button not level with a field of the same dialog', () => {
    expect(shown(confirmation(true))).toEqual([
      'button not level with the field beside it (top 11px higher, bottom 11px higher): ' +
        'button.btn "Keep it"  <->  select#status',
    ])
  })

  // A long form whose save bar keeps to the foot of the window, a field of the form scrolled to the line of its button.
  const saveBar = (position: string, isFieldInBar: boolean): LayoutSnapshot =>
    snapshotOf([
      BODY,
      nodeOf({ index: 1, parent: 0, tag: 'form', rects: [rect(0, 0, 390, 900)] }),
      nodeOf({ index: 2, parent: 1, tag: 'div', position, rects: [rect(0, 0, 390, 70)], backgroundColor: WHITE }),
      nodeOf({
        index: 3,
        parent: isFieldInBar ? 2 : 1,
        tag: 'input',
        label: 'input#ends',
        control: 'field',
        rects: [rect(0, 20, 250, 60)],
        ...FRAMED,
      }),
      nodeOf({
        index: 4,
        parent: 2,
        tag: 'button',
        label: 'button.btn "Save"',
        control: 'button',
        rects: [rect(266, 9, 340, 49)],
        ...FILLED,
      }),
    ])

  it.each(['sticky', 'fixed'])('passes a button of a %s bar beside a field beneath it', (position: string) => {
    expect(shown(saveBar(position, false))).toEqual([])
  })

  it('reports a button not level with a field of the same pinned bar, or of one that scrolls along', () => {
    const finding: string =
      'button not level with the field beside it (top 11px higher, bottom 11px higher): ' +
      'button.btn "Save"  <->  input#ends'
    expect(shown(saveBar('sticky', true))).toEqual([finding])
    expect(shown(saveBar('static', false))).toEqual([finding])
  })

  // A toolbar with a month select above a long table that scrolls in a box of its own: a row scrolled up past the
  // top of the box keeps its add button at the line of the select, out of sight behind the toolbar.
  const scrolledTable = (button: LayoutRect): LayoutSnapshot =>
    snapshotOf([
      BODY,
      nodeOf({ index: 1, parent: 0, tag: 'form', rects: [rect(0, 0, 390, 60)] }),
      nodeOf({
        index: 2,
        parent: 1,
        tag: 'select',
        label: 'select#month',
        control: 'field',
        rects: [rect(0, 20, 250, 60)],
        ...FRAMED,
      }),
      nodeOf({ index: 3, parent: 0, tag: 'div', overflowX: 'auto', overflowY: 'auto', rects: [rect(0, 80, 390, 400)] }),
      nodeOf({ index: 4, parent: 3, tag: 'table', rects: [rect(0, -300, 390, 600)] }),
      nodeOf({
        index: 5,
        parent: 4,
        tag: 'button',
        label: 'button.add',
        control: 'button',
        rects: [button],
        ...FILLED,
      }),
    ])

  it('passes a button its scroll container holds out of sight beside a field outside it', () => {
    expect(shown(scrolledTable(rect(266, 24, 290, 48)))).toEqual([])
  })

  it('reports a button of a scroll container that shows beside a field', () => {
    expect(shown(scrolledTable(rect(266, 56, 290, 96)))).toEqual([
      'button not level with the field beside it (top 36px lower, bottom 36px lower): button.add  <->  select#month',
    ])
  })

  it('judges the label that draws a field box around its input, not the input', () => {
    const snapshot: LayoutSnapshot = snapshotOf([
      BODY,
      nodeOf({ index: 1, parent: 0, tag: 'form', rects: [rect(0, 0, 390, 100)] }),
      nodeOf({ index: 2, parent: 1, tag: 'label', label: 'label.input', rects: [rect(0, 20, 250, 60)], ...FRAMED }),
      nodeOf({ index: 3, parent: 2, tag: 'input', label: 'input#q', control: 'field', rects: [rect(30, 21, 248, 59)] }),
      nodeOf({
        index: 4,
        parent: 1,
        tag: 'button',
        label: 'button "Go"',
        control: 'button',
        rects: [rect(266, 24, 340, 64)],
        ...FILLED,
      }),
    ])
    expect(shown(snapshot)).toEqual([
      'button not level with the field beside it (top 4px lower, bottom 4px lower): button "Go"  <->  label.input',
    ])
  })

  it('judges the input itself where the painted ancestor holds the button too', () => {
    const snapshot: LayoutSnapshot = snapshotOf([
      BODY,
      nodeOf({ index: 1, parent: 0, tag: 'div', label: 'div.card', rects: [rect(0, 0, 390, 100)], ...FRAMED }),
      nodeOf({ index: 2, parent: 1, tag: 'input', label: 'input#q', control: 'field', rects: [rect(10, 20, 250, 60)] }),
      nodeOf({
        index: 3,
        parent: 1,
        tag: 'button',
        label: 'button "Go"',
        control: 'button',
        rects: [rect(266, 20, 340, 60)],
        ...FILLED,
      }),
    ])
    expect(shown(snapshot)).toEqual([])
  })

  it('takes a link drawn as a box for a button, and leaves a plain link alone', () => {
    expect(shown(row(rect(0, 20, 250, 60), rect(266, 24, 340, 64), { tag: 'a', control: undefined }))).toHaveLength(1)
    expect(
      shown(
        row(rect(0, 20, 250, 60), rect(266, 24, 340, 64), {
          tag: 'a',
          control: undefined,
          backgroundColor: 'rgba(0, 0, 0, 0)',
        }),
      ),
    ).toEqual([])
  })

  it('compares a button with the nearest field on each side only', () => {
    const snapshot: LayoutSnapshot = snapshotOf([
      BODY,
      nodeOf({ index: 1, parent: 0, tag: 'form', rects: [rect(0, 0, 390, 100)] }),
      nodeOf({
        index: 2,
        parent: 1,
        tag: 'input',
        label: 'input#from',
        control: 'field',
        rects: [rect(0, 10, 100, 50)],
        ...FRAMED,
      }),
      nodeOf({
        index: 3,
        parent: 1,
        tag: 'select',
        label: 'select#to',
        control: 'field',
        rects: [rect(116, 20, 216, 60)],
        ...FRAMED,
      }),
      nodeOf({
        index: 4,
        parent: 1,
        tag: 'button',
        label: 'button "Go"',
        control: 'button',
        rects: [rect(232, 20, 300, 60)],
        ...FILLED,
      }),
    ])
    expect(shown(snapshot)).toEqual([])
  })

  it('leaves a button that wraps or is hidden alone', () => {
    expect(
      shown(
        row(rect(0, 20, 250, 60), rect(266, 24, 340, 64), { rects: [rect(266, 24, 340, 44), rect(0, 44, 60, 64)] }),
      ),
    ).toEqual([])
    expect(shown(row(rect(0, 20, 250, 60), rect(266, 24, 340, 64), { visibility: 'hidden' }))).toEqual([])
  })

  it('is one of the resting scan rules', () => {
    expect(
      restingCandidates(row(rect(0, 20, 250, 60), rect(266, 24, 340, 64))).map(
        (candidate: CandidateFinding): string => candidate.rule,
      ),
    ).toContain('control-level')
  })
})

// An element as the page step reads it: its tag and the attributes it carries.
const elementOf = (tagName: string, attributes: Readonly<Record<string, string>> = {}): PageElement =>
  ({ tagName, getAttribute: (name: string): string | null => attributes[name] ?? null }) as unknown as PageElement

describe('what a form control is to a reader', () => {
  it.each([
    ['BUTTON', {}],
    ['INPUT', { type: 'submit' }],
    ['INPUT', { type: 'Reset' }],
    ['INPUT', { type: 'button' }],
    ['INPUT', { type: 'image' }],
    ['DIV', { role: 'button' }],
  ])('takes %s %j for a button', (tag: string, attributes: Readonly<Record<string, string>>) => {
    expect(controlOf(elementOf(tag, attributes))).toBe('button')
  })

  it.each([
    ['INPUT', {}],
    ['INPUT', { type: 'search' }],
    ['INPUT', { type: 'file' }],
    ['INPUT', { type: 'date' }],
    ['SELECT', {}],
    ['TEXTAREA', {}],
  ])('takes %s %j for a field', (tag: string, attributes: Readonly<Record<string, string>>) => {
    expect(controlOf(elementOf(tag, attributes))).toBe('field')
  })

  it.each([
    ['INPUT', { type: 'hidden' }],
    ['INPUT', { type: 'checkbox' }],
    ['INPUT', { type: 'radio' }],
    ['INPUT', { type: 'range' }],
    ['INPUT', { type: 'color' }],
    ['A', {}],
    ['DIV', {}],
  ])('takes %s %j for no control', (tag: string, attributes: Readonly<Record<string, string>>) => {
    expect(controlOf(elementOf(tag, attributes))).toBeUndefined()
  })
})
