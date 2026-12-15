// The key that names where an element sits among the measured elements, read from a real document: each
// ancestor's tag and position among its measured siblings, with the measured elements listed once per key.
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import {
  isClosedDetails,
  isHiddenByDisclosure,
  isOutsideView,
  keyOfElement,
  measuredElements,
} from '@/browser/layout/layout-elements.js'
import type { ElementTools, PageElement } from '@/browser/layout/layout-page.js'

const TOOLS: ElementTools = { isClosedDetails, isHiddenByDisclosure, isOutsideView, measuredElements, keyOfElement }

const elementOf = (tag: string, id: string, ...children: readonly HTMLElement[]): HTMLElement => {
  const element: HTMLElement = document.createElement(tag)
  element.setAttribute('id', id)
  element.append(...children)
  return element
}

// A page whose main holds a paragraph, a closed disclosure with a folded paragraph, and a section with a span.
beforeEach(() => {
  document.body.append(
    elementOf(
      'main',
      'main',
      elementOf('p', 'intro'),
      elementOf('details', 'more', elementOf('summary', 'toggle'), elementOf('p', 'folded')),
      elementOf('section', 'content', elementOf('span', 'deep')),
    ),
  )
})

afterEach(() => {
  document.body.replaceChildren()
})

const measuredById = (id: string): PageElement => {
  const element: PageElement | undefined = measuredElements(TOOLS).find(
    (candidate: PageElement): boolean => candidate.id === id,
  )
  if (element === undefined) {
    throw new Error(`no measured element #${id}`)
  }
  return element
}

// Steps whose listing of the measured elements answers only the first time it is asked, and with nothing after:
// a key that listed them again for an ancestor would find that ancestor among no measured siblings.
const listingOnce = (): ElementTools => {
  const listings: Iterator<readonly PageElement[], undefined> = [measuredElements(TOOLS)][Symbol.iterator]()
  return { ...TOOLS, measuredElements: (): readonly PageElement[] => listings.next().value ?? [] }
}

describe('the key of a measured element', () => {
  it("names each ancestor's tag and position among its measured siblings, skipping a folded one", () => {
    expect(keyOfElement(measuredById('deep'), TOOLS)).toBe('body/main:0/section:2/span:0')
    expect(keyOfElement(measuredById('toggle'), TOOLS)).toBe('body/main:0/details:1/summary:0')
  })

  it('counts only the siblings a marked view leaves measured', () => {
    document.querySelector('#content')?.setAttribute('data-airness-view', '')
    expect(keyOfElement(measuredById('deep'), TOOLS)).toBe('body/main:0/section:0/span:0')
  })

  it('lists the measured elements once for the whole chain of ancestors', () => {
    const deep: PageElement = measuredById('deep')
    expect(keyOfElement(deep, listingOnce())).toBe('body/main:0/section:2/span:0')
  })
})
