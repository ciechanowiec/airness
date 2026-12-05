// The page side of the rendering pass's rule `text-resampled`: at rest and after each scroll step, every element
// in view that sets text and holds a transform is read twice, a moment apart, and kept only when its transform
// stayed the same, so what a running motion passes through is not judged. Each is marked with an index that finds
// it again for its label and exemptions. The verdict is decided in `text-resampling-policy`; the page function is
// self-contained: Playwright ships it as text.
import type { Page } from '@playwright/test'
import { type TargetFacts, targetFacts } from '#src/browser/layout/layout'
import { type FindingPlace, findingAt } from '#src/browser/scan/browser-findings'
import { carried } from '#src/browser/sweep/interaction/sweep-interaction'
import type { ComputedStyleOf, DomDocument } from './sweep-records.js'
import { EMPTY_VISIT, merged, type Visit } from './sweep-records.js'
import { TEXT_RESAMPLED_RULE, type TransformFacts, textResampledMessage } from './text-resampling-policy.js'

// The browser surface the page function below touches, declared for the reason `settle.ts` records.
declare const document: DomDocument
declare const getComputedStyle: ComputedStyleOf

/** The attribute marking each element read with a transform, by its index. */
const TRANSFORMED_ATTRIBUTE: string = 'data-airness-transformed'

/** How long the page waits between its two readings, in milliseconds: a few frames. */
const STEADY_MS: number = 120

// Every element in view that sets text and holds a transform, a rotation or a scale, other than one running an
// animation or a transition, read twice `steadyMs` apart and answered only when the two readings agree. An element
// keeps the index it was first marked with, so a reading after a scroll names the same element the same way.
const transformedTextInPage = async ([attribute, steadyMs]: readonly [string, number]): Promise<
  readonly TransformFacts[]
> => {
  const isInView = (element: Element): boolean => {
    const box: DOMRect = element.getBoundingClientRect()
    const root: Element = document.documentElement
    return box.bottom > 0 && box.right > 0 && box.top < root.clientHeight && box.left < root.clientWidth
  }
  const isStill = (element: Element): boolean =>
    !element.getAnimations().some((animation: Animation): boolean => animation.playState === 'running')
  const hasText = (element: Element): boolean =>
    element instanceof HTMLElement &&
    element.checkVisibility({ opacityProperty: true }) &&
    element.textContent.trim() !== ''
  const read = (): ReadonlyMap<Element, Omit<TransformFacts, 'index'>> =>
    new Map(
      Array.from(document.querySelectorAll('body *'))
        .filter((element: Element): boolean => hasText(element) && isInView(element) && isStill(element))
        .map((element: Element): readonly [Element, Omit<TransformFacts, 'index'>] => {
          const style: CSSStyleDeclaration = getComputedStyle(element)
          return [element, { transform: style.transform, rotate: style.rotate, scale: style.scale }]
        })
        .filter(([, facts]: readonly [Element, Omit<TransformFacts, 'index'>]): boolean =>
          [facts.transform, facts.rotate, facts.scale].some(
            (value: string): boolean => value !== 'none' && value !== '',
          ),
        ),
    )
  const first: ReadonlyMap<Element, Omit<TransformFacts, 'index'>> = read()
  await new Promise<void>((resolve: () => void): void => {
    setTimeout(resolve, steadyMs)
  })
  const steady: readonly (readonly [Element, Omit<TransformFacts, 'index'>])[] = Array.from(read()).filter(
    ([element, facts]: readonly [Element, Omit<TransformFacts, 'index'>]): boolean =>
      JSON.stringify(first.get(element)) === JSON.stringify(facts),
  )
  return steady.map(([element, facts]: readonly [Element, Omit<TransformFacts, 'index'>]): TransformFacts => {
    const marked: string | null = element.getAttribute(attribute)
    const index: number =
      marked === null ? document.querySelectorAll(`[${CSS.escape(attribute)}]`).length : Number(marked)
    element.setAttribute(attribute, String(index))
    return { index, ...facts }
  })
}

/**
 * Read every element in view that sets text under a transform the page holds still, marking each so it is found
 * again.
 * @param page the page at rest.
 * @returns what was read, one entry per element.
 */
export const readTransformedText = async (page: Page): Promise<readonly TransformFacts[]> =>
  await page.evaluate(transformedTextInPage, [TRANSFORMED_ATTRIBUTE, STEADY_MS] as const)

/**
 * Judge every element read at rest or after a scroll step whose transform draws its text resampled, once each.
 * @param page the page the elements were read on.
 * @param place where the findings were made.
 * @param read what `readTransformedText` answered at each sample.
 * @returns the findings with the exemptions their elements carry.
 */
export const resampledTextVisits = async (
  page: Page,
  place: FindingPlace,
  read: readonly TransformFacts[],
): Promise<Visit> => {
  const judged: readonly TransformFacts[] = [
    ...new Map(
      read
        .filter((facts: TransformFacts): boolean => textResampledMessage('', facts) !== undefined)
        .map((facts: TransformFacts): readonly [number, TransformFacts] => [facts.index, facts]),
    ).values(),
  ]
  const visits: readonly Visit[] = await Promise.all(
    judged.map(async (facts: TransformFacts): Promise<Visit> => {
      const target: TargetFacts | undefined = await targetFacts(
        page,
        `[${TRANSFORMED_ATTRIBUTE}="${String(facts.index)}"]`,
      )
      const message: string | undefined = textResampledMessage(target?.label ?? 'an element', facts)
      return message === undefined ? EMPTY_VISIT : carried(findingAt(place, TEXT_RESAMPLED_RULE, message), target)
    }),
  )
  return merged(visits)
}
