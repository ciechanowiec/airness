// What discovery reads from a settled page, in page functions: the breakpoints and colour schemes its stylesheets
// respond to, and its controls and links.
import type { Page } from '@playwright/test'
import type { AlternateLink } from '#src/browser/scan/browser-discovery'
import { CONTROLS, type CssRule, type DomDocument, type DomElement } from './sweep-shared.js'

// The browser surface the page functions below touch, declared for the reason `settle.ts` records.
declare const document: DomDocument

/** What the stylesheets of a page say about its breakpoints and colour schemes. */
interface MediaFacts {
  /** The width conditions of the media rules that style an element of this page. */
  readonly mediaTexts: readonly string[]
  readonly hasDarkMedia: boolean
}

/** What a page links to, its canonical address, and how many controls it has. */
interface LinkFacts {
  /** The page's `<link rel="canonical">` href, or empty. */
  readonly canonical: string
  readonly controls: number
  readonly hrefs: readonly string[]
  readonly alternates: readonly AlternateLink[]
  /** The `hx-get` values of the page, the fragments htmx would request from it. */
  readonly fragments: readonly string[]
  /** The page's title, the language it is written in and the text it shows, which tell it from another page. */
  readonly title: string
  readonly language: string
  readonly text: string
}

/** What discovery reads from a settled page. */
export type PageFacts = MediaFacts & LinkFacts

// Read through the CSSOM, so a breakpoint in any stylesheet the page loaded counts, nested at-rules
// included. A stylesheet from another origin cannot be read and has already been blocked anyway.
const mediaFactsInPage = (): MediaFacts => {
  const rulesOf = (sheet: { readonly cssRules?: ArrayLike<CssRule> }): readonly CssRule[] => {
    try {
      return Array.from(sheet.cssRules ?? []).flatMap((rule: CssRule): readonly CssRule[] => [rule, ...rulesOf(rule)])
    } catch {
      return []
    }
  }
  const rules: readonly CssRule[] = Array.from(document.styleSheets).flatMap(
    (sheet: { readonly cssRules?: ArrayLike<CssRule> }): readonly CssRule[] => rulesOf(sheet),
  )
  // A media rule moves this page only when a rule inside it styles an element here. A stylesheet
  // shipping every breakpoint of a utility framework would otherwise add edges no element responds
  // to. State and pseudo-element parts are removed before matching, which can only widen the match.
  const isStyling = (rule: CssRule): boolean => {
    const selector: string = (rule.selectorText ?? '').replaceAll(/(?<!\\)::?[a-z-]+(?:\([^)]*\))?/giu, '').trim()
    if (rule.selectorText === undefined) {
      return false
    }
    try {
      return document.querySelector(selector === '' ? '*' : selector) !== null
    } catch {
      return true
    }
  }
  const mediaRules: readonly CssRule[] = rules.filter((rule: CssRule): boolean => rule.media !== undefined)
  const mediaTexts: readonly string[] = mediaRules
    .filter((rule: CssRule): boolean => rulesOf(rule).some((inner: CssRule): boolean => isStyling(inner)))
    .flatMap((rule: CssRule): readonly string[] => [rule.media?.mediaText ?? ''])
  return {
    mediaTexts: [...new Set<string>(mediaTexts)],
    hasDarkMedia: mediaRules.some((rule: CssRule): boolean =>
      (rule.media?.mediaText ?? '').includes('prefers-color-scheme'),
    ),
  }
}

// What the page links to and how many controls it has, read in a page function of its own beside the media.
const linkFactsInPage = (controls: string): LinkFacts => {
  // What a script or a style holds is no text of the page, and may differ between two answers of one page.
  const shownText: string = Array.from(document.body.querySelectorAll('*:not(script, style, template, noscript)'))
    .flatMap((element: Element): readonly ChildNode[] => Array.from(element.childNodes))
    .filter((child: ChildNode): boolean => child.nodeType === Node.TEXT_NODE)
    .map((child: ChildNode): string => (child.textContent ?? '').trim())
    .filter((text: string): boolean => text !== '')
    .join(' ')
  return {
    title: document.title.replaceAll(/\s+/gu, ' ').trim(),
    language: document.documentElement.lang.toLowerCase(),
    text: shownText,
    canonical: document.querySelector('link[rel="canonical"]')?.getAttribute('href') ?? '',
    controls: document.querySelectorAll(controls).length,
    hrefs: Array.from(
      document.querySelectorAll('a[href]'),
      (anchor: DomElement): string => anchor.getAttribute('href') ?? '',
    ),
    alternates: Array.from(
      document.querySelectorAll('link[rel="alternate"][hreflang]'),
      (link: DomElement): AlternateLink => ({
        hreflang: link.getAttribute('hreflang') ?? '',
        href: link.getAttribute('href') ?? '',
      }),
    ),
    fragments: Array.from(
      document.querySelectorAll<HTMLElement>('[hx-get], [data-hx-get]'),
      (element: HTMLElement): string => element.getAttribute('hx-get') ?? element.dataset['hxGet'] ?? '',
    ),
  }
}

/**
 * Read what discovery needs from a settled page: its breakpoints, colour schemes, controls and links.
 * @param page the page, settled.
 * @returns the facts.
 */
export const readPageFacts = async (page: Page): Promise<PageFacts> => ({
  ...(await page.evaluate(mediaFactsInPage)),
  ...(await page.evaluate(linkFactsInPage, CONTROLS)),
})
