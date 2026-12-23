// Whether a link to a section of the page leaves its heading in view (rule `section-obscured`).
//
// The browser puts the section a link names at the very top of the window, where a header pinned there lies over it,
// so a reader lands on the second paragraph and takes it for the first. `scroll-padding-top` on `html`, or
// `scroll-margin-top` on the section, leaves room for the header. Each link is followed as a reader follows it, by a
// click, since a page may put the section in place itself. Only a page that pins something is judged, and only a
// section that opens with a heading, whose place is what tells the reader where they are.
import type { Page } from '@playwright/test'
import { type TargetFacts, targetFacts } from '#src/browser/layout/layout'
import { type FindingPlace, findingAt } from '#src/browser/scan/browser-findings'
import { type DomDocument, EMPTY_VISIT, merged, type Visit } from '#src/browser/sweep/sweep-shared'
import { scrollRest } from './sweep-focus-walk.js'
import type { CarryFinding } from './sweep-pointer-only.js'

/** The rule a section whose heading a pinned box covers is reported under. */
export const SECTION_RULE: string = 'section-obscured'

declare const document: DomDocument

const LINK_ATTRIBUTE: string = 'data-airness-section-link'
const SECTION_ATTRIBUTE: string = 'data-airness-section'

// A table of contents names many sections and all of them meet the same header, so the first of them decide.
const MAX_SECTIONS: number = 8

/** One link to a section, marked by its number. */
interface SectionLink {
  readonly index: number
  readonly address: string
}

const HEADINGS: string = 'h1, h2, h3, h4, h5, h6, [role="heading"]'

const sectionLinksInPage = ([attribute, limit]: readonly [string, number]): readonly SectionLink[] => {
  const hasPinned: boolean = Array.from(document.querySelectorAll('body *')).some(
    (element: Element): boolean =>
      ['fixed', 'sticky'].includes(getComputedStyle(element).position) && element.checkVisibility(),
  )
  const links: readonly HTMLAnchorElement[] = Array.from(
    document.querySelectorAll<HTMLAnchorElement>('a[href^="#"]'),
  ).filter((link: HTMLAnchorElement): boolean => link.hash.length > 1 && link.checkVisibility())
  return links
    .filter(
      (link: HTMLAnchorElement, index: number): boolean =>
        hasPinned && links.findIndex((other: HTMLAnchorElement): boolean => other.hash === link.hash) === index,
    )
    .slice(0, limit)
    .map((link: HTMLAnchorElement, index: number): SectionLink => {
      link.setAttribute(attribute, String(index))
      return { index, address: link.hash }
    })
}

const clickInPage = (selector: string): void => {
  document.querySelector<HTMLElement>(selector)?.click()
}

// The heading of the section a followed link leads to: the section itself, or the first heading in it. It is marked, so
// a finding names it.
const hasMarkedHeadingInPage = ([address, attribute, headings]: readonly [string, string, string]): boolean => {
  const name: string = decodeURIComponent(address.slice(1))
  const section: Element | null = document.querySelector(`[id="${CSS.escape(name)}"]`)
  const heading: Element | null | undefined =
    section?.matches(headings) === true ? section : section?.querySelector(headings)
  document.querySelector(`[${CSS.escape(attribute)}]`)?.removeAttribute(attribute)
  heading?.setAttribute(attribute, '')
  return heading?.checkVisibility() === true
}

// The pinned box over the start of the marked heading, halfway down its first line, or nothing.
const coverInPage = (attribute: string): string => {
  const heading: Element | null = document.querySelector(`[${CSS.escape(attribute)}]`)
  const box: DOMRect | undefined = heading?.getBoundingClientRect()
  if (heading === null || box === undefined) {
    return ''
  }
  const half: number = 0.5
  const reach: number = 16
  const line: number = Number(getComputedStyle(heading).lineHeight.replace('px', '')) || box.height
  const pinnedOf = (element: Element | null): Element | null =>
    element === null || ['fixed', 'sticky'].includes(getComputedStyle(element).position)
      ? element
      : pinnedOf(element.parentElement)
  const cover: Element | null = pinnedOf(
    document.elementFromPoint(
      box.left + Math.min(reach, box.width * half),
      box.top + Math.min(line, box.height) * half,
    ),
  )
  return cover === null || cover.contains(heading) || heading.contains(cover)
    ? ''
    : [cover.tagName.toLowerCase(), cover.id].filter((part: string): boolean => part !== '').join('#')
}

const followed = async (
  page: Page,
  place: FindingPlace,
  link: SectionLink,
  carry: CarryFinding,
): Promise<Visit | undefined> => {
  const before: string = new URL(page.url()).pathname
  await page.evaluate(clickInPage, `[${LINK_ATTRIBUTE}="${String(link.index)}"]`)
  await scrollRest(page)
  if (new URL(page.url()).pathname !== before) {
    return undefined
  }
  const hasHeading: boolean = await page.evaluate(hasMarkedHeadingInPage, [
    link.address,
    SECTION_ATTRIBUTE,
    HEADINGS,
  ] as const)
  const cover: string = hasHeading ? await page.evaluate(coverInPage, SECTION_ATTRIBUTE) : ''
  if (cover === '') {
    return EMPTY_VISIT
  }
  const facts: TargetFacts | undefined = await targetFacts(page, `[${SECTION_ATTRIBUTE}]`)
  return carry(
    findingAt(
      { ...place, state: 'section link' },
      SECTION_RULE,
      `the link to ${link.address} lands with ${facts?.label ?? 'its heading'} under ${cover}; set scroll-padding-top ` +
        'on html to the height of what is pinned',
    ),
    facts,
  )
}

/**
 * Follow the links of a page to its own sections, and report each heading a pinned box covers.
 * @param page the page, held still.
 * @param place where the page is loaded.
 * @param carry how a finding is judged against the heading's exemptions.
 * @returns the findings; the rest of the links are left once one of them leaves the page.
 */
export const sectionLinksVisit = async (page: Page, place: FindingPlace, carry: CarryFinding): Promise<Visit> => {
  const links: readonly SectionLink[] = await page.evaluate(sectionLinksInPage, [LINK_ATTRIBUTE, MAX_SECTIONS] as const)
  const visits: readonly (Visit | undefined)[] = await links.reduce(
    async (earlier: Promise<readonly (Visit | undefined)[]>, link: SectionLink) => {
      const done: readonly (Visit | undefined)[] = await earlier
      return done.includes(undefined) ? done : [...done, await followed(page, place, link, carry)]
    },
    Promise.resolve<readonly (Visit | undefined)[]>([]),
  )
  return merged(visits.filter((visit: Visit | undefined): visit is Visit => visit !== undefined))
}
