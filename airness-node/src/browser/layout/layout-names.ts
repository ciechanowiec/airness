// Which of several like controls a finding means: the element's name and its box, printed after the finding.
//
// A finding names its element by a tag, its first two classes and its own text, which is how the same element is
// recognised across states, viewports and engines. Two icon buttons of one toolbar share that label, and a reader
// cannot tell which one fails. The name and the box tell them apart, but both change with the state, the language and
// the width, so they are printed beside the label and take no part in what makes two findings the same.
import { isAncestorOf, type LayoutNode, type LayoutRect, type LayoutSnapshot } from './layout-snapshot.js'

/** An element, as far as reading its name needs it. */
export interface NamedElement {
  readonly tagName: string
  readonly textContent: string | null
  readonly labels?: ArrayLike<{ readonly textContent: string | null }> | null
  readonly getAttribute: (name: string) => string | null
}

// The browser global the page function below reads, declared for the reason `settle.ts` records.
declare const document: {
  readonly querySelector: (selectors: string) => { readonly textContent: string | null } | null
}

/**
 * The name an element is announced by, or the nearest thing to it the page writes: the elements its
 * `aria-labelledby` names, its `aria-label`, its label as a form control, its alternative text, its own text and that
 * of what it holds, its title, or its placeholder. It runs in the page, so it reads nothing outside its parameter.
 * @param element the element.
 * @returns the first of them that holds text, or nothing.
 */
export const nameOf = (element: NamedElement): string => {
  const attribute = (name: string): string => element.getAttribute(name) ?? ''
  const isChoice: boolean = ['select', 'textarea'].includes(element.tagName.toLowerCase())
  const names: readonly string[] = [
    attribute('aria-labelledby')
      .split(/\s+/u)
      .filter((id: string): boolean => id !== '')
      .map((id: string): string => document.querySelector(`#${CSS.escape(id)}`)?.textContent ?? '')
      .join(' '),
    attribute('aria-label'),
    Array.from(element.labels ?? [], (label): string => label.textContent ?? '').join(' '),
    attribute('alt'),
    isChoice ? '' : (element.textContent ?? ''),
    attribute('title'),
    attribute('placeholder'),
  ]
  return names.find((name: string): boolean => name.trim() !== '') ?? ''
}

/** One element a finding is about: its label, its name and its box in the document. */
export interface NamedSubject {
  readonly label: string
  readonly name: string
  readonly box: LayoutRect | undefined
}

/** The longest name printed, in characters. */
const MAXIMUM_NAME: number = 40

const shortened = (name: string): string => {
  const characters: readonly string[] = Array.from(name.replaceAll(/\s+/gu, ' ').trim())
  return characters.length > MAXIMUM_NAME ? `${characters.slice(0, MAXIMUM_NAME).join('')}...` : characters.join('')
}

const boxText = (box: LayoutRect): string => {
  const [left, top, width, height]: readonly string[] = [
    box.left,
    box.top,
    box.right - box.left,
    box.bottom - box.top,
  ].map((length: number): string => String(Math.round(length)))
  return ` at ${left ?? ''},${top ?? ''} ${width ?? ''}x${height ?? ''}`
}

/**
 * One element as a finding names it beside its label: `a.btn "Next month" at 294,290 32x32`, in CSS pixels from the
 * top left corner of the document.
 * @param subject the element.
 * @param subject.label its label.
 * @param subject.name its name.
 * @param subject.box its box in the document, where it has one.
 * @returns the label without its own text, then the name, or that text where there is no name, and the box.
 */
export const subjectText = ({ label, name, box }: NamedSubject): string => {
  const [selector = '', ...own]: readonly string[] = label.split(' "')
  const text: string = shortened(name === '' ? own.join(' "').replace(/"$/u, '') : name)
  const quoted: string = text === '' ? '' : ` "${text}"`
  return `${selector}${quoted}${box === undefined ? '' : boxText(box)}`
}

// The text an element shows of its own and in what it holds, which names a button that wraps its text in a span.
const textWithin = (snapshot: LayoutSnapshot, node: LayoutNode): string =>
  snapshot.nodes
    .filter((each: LayoutNode): boolean => each === node || isAncestorOf(snapshot, node, each))
    .flatMap((each: LayoutNode): readonly string[] => each.ownTexts)
    .join(' ')

/**
 * One measured element as a finding names it beside its label.
 * @param snapshot the measured page.
 * @param node the element.
 * @returns the text `subjectText` writes of its accessible label, its text or its title, and its first box.
 */
export const nodeSubject = (snapshot: LayoutSnapshot, node: LayoutNode): string => {
  const [box]: readonly LayoutRect[] = node.rects
  return subjectText({ label: node.label, name: node.ariaLabel || textWithin(snapshot, node) || node.title, box })
}
