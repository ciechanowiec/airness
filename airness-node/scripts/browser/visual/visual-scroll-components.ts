// The visual fixture's pages that only a scrolled page shows to be wrong: one that takes the scroll over
// once the reader stops, and one whose text waits for an observer that never reports it. Each page renders
// the same markup in both modes; the defect is only in how it answers the scroll.

/** A fixture page's body with its defect, and the same markup repaired. */
interface ScrollVariant {
  readonly defect: string
  readonly valid: string
}

/**
 * Sections a phone's viewport tall. When `snaps` is set, the document is moved to the nearest section a
 * moment after the scroll events stop, as a full-page section library does. Otherwise the page scrolls
 * natively and pins a band while the sections pass, which moves nothing and must pass.
 */
const SNAP: string = [
  "'use client'",
  "import { useEffect } from 'react'",
  '',
  "const SECTIONS: readonly string[] = ['First', 'Second', 'Third', 'Fourth']",
  'const SNAP_DELAY_MS = 150',
  '',
  'export function Snap({ snaps }: { snaps: boolean }): React.JSX.Element {',
  '  useEffect((): (() => void) | undefined => {',
  '    if (!snaps) {',
  '      return undefined',
  '    }',
  '    let timer: number | undefined',
  '    const snap = (): void => {',
  '      window.clearTimeout(timer)',
  '      timer = window.setTimeout((): void => {',
  '        const height: number = window.innerHeight',
  "        window.scrollTo({ top: Math.round(window.scrollY / height) * height, behavior: 'instant' })",
  '      }, SNAP_DELAY_MS)',
  '    }',
  "    window.addEventListener('scroll', snap, { passive: true })",
  '    return (): void => {',
  '      window.clearTimeout(timer)',
  "      window.removeEventListener('scroll', snap)",
  '    }',
  '  }, [snaps])',
  '  return (',
  '    <div className="snap-track">',
  '      <div className="snap-band" aria-hidden="true" />',
  '      {SECTIONS.map((name: string): React.JSX.Element => (',
  '        <section key={name} className="snap-section">',
  "          <h2>{name + ' section'}</h2>",
  '          <p>Each section is as tall as the viewport.</p>',
  '        </section>',
  '      ))}',
  '    </div>',
  '  )',
  '}',
  '',
].join('\n')

/**
 * A panel taller than a phone's viewport, faded in once an observer reports the given share of it in view.
 * Asking for nine tenths of a panel that can never be nine tenths in view leaves it transparent for good;
 * asking for any of it reveals it as it arrives.
 */
const REVEAL: string = [
  "'use client'",
  "import { useEffect, useRef, useState } from 'react'",
  '',
  'export function Reveal({ threshold }: { threshold: number }): React.JSX.Element {',
  '  const panel = useRef<HTMLDivElement>(null)',
  '  const [isShown, setShown] = useState(false)',
  '  useEffect((): (() => void) | undefined => {',
  '    const element: HTMLDivElement | null = panel.current',
  '    if (element === null) {',
  '      return undefined',
  '    }',
  '    const isArrived = (entry: IntersectionObserverEntry): boolean =>',
  '      entry.isIntersecting && entry.intersectionRatio >= threshold',
  '    const observer: IntersectionObserver = new IntersectionObserver(',
  '      (entries: IntersectionObserverEntry[]): void => {',
  '        if (entries.some(isArrived)) {',
  '          setShown(true)',
  '          observer.disconnect()',
  '        }',
  '      },',
  '      { threshold },',
  '    )',
  '    observer.observe(element)',
  '    return (): void => observer.disconnect()',
  '  }, [threshold])',
  '  return (',
  '    <>',
  '      <p className="reveal-lead">The panel below fades in as it arrives.</p>',
  "      <div ref={panel} className={isShown ? 'reveal-panel shown' : 'reveal-panel'}>",
  '        <h2>Revealed panel</h2>',
  '        <p>Text a reader scrolled here to read.</p>',
  '      </div>',
  '    </>',
  '  )',
  '}',
  '',
].join('\n')

/**
 * A ledger wider than a phone in a box that scrolls sideways. When `swallows` is set, a wheel handler cancels every
 * gesture back towards its start, as a carousel that turns backward gestures into its own navigation does; otherwise
 * the handler only reads the gesture, which must pass.
 */
const SWALLOW: string = [
  "'use client'",
  "import { useEffect, useRef } from 'react'",
  '',
  "const MONTHS: readonly string[] = ['January', 'February', 'March', 'April', 'May', 'June']",
  '',
  'export function Swallow({ swallows }: { swallows: boolean }): React.JSX.Element {',
  '  const box = useRef<HTMLDivElement>(null)',
  '  useEffect((): (() => void) | undefined => {',
  '    const element: HTMLDivElement | null = box.current',
  '    if (element === null) {',
  '      return undefined',
  '    }',
  '    const answer = (event: WheelEvent): void => {',
  '      if (swallows && event.deltaX < 0) {',
  '        event.preventDefault()',
  '      }',
  '    }',
  "    element.addEventListener('wheel', answer, { passive: false })",
  "    return (): void => element.removeEventListener('wheel', answer)",
  '  }, [swallows])',
  '  return (',
  '    <div ref={box} className="swallow-scroll" tabIndex={0} role="region" aria-label="Rainfall by month">',
  '      <table>',
  '        <thead><tr>{MONTHS.map((month: string): React.JSX.Element => <th key={month} scope="col">{month}</th>)}</tr></thead>',
  '        <tbody><tr>{MONTHS.map((month: string, index: number): React.JSX.Element => <td key={month}>{String(40 + index)} mm</td>)}</tr></tbody>',
  '      </table>',
  '    </div>',
  '  )',
  '}',
  '',
].join('\n')

/** The client components these pages render, by the name a page imports each under. */
export const SCROLL_COMPONENTS: Readonly<Record<string, string>> = { Reveal: REVEAL, Snap: SNAP, Swallow: SWALLOW }

// A panel pinned as tall as the viewport that cuts off what it holds: its cards need about 620 CSS px, which every
// tall viewport gives them and the short window of a zoomed desktop does not. Repaired, the panel lets go of its
// height and its pin where the window is shorter than its content.
const shortPanel = (className: string): string =>
  `<section className="${className}" aria-label="Pinned offers"><h2>This week</h2>` +
  ['Two tickets', 'Family pass', 'Season card']
    .map((offer: string): string => `<div className="short-card"><p>${offer}</p></div>`)
    .join('') +
  '</section>'

/** Each page's body in both modes, by its route. */
export const SCROLL_PAGES: Readonly<Record<string, ScrollVariant>> = {
  'scroll-hijack': { defect: '<Snap snaps={true} />', valid: '<Snap snaps={false} />' },
  'unrevealed-content': { defect: '<Reveal threshold={0.9} />', valid: '<Reveal threshold={0} />' },
  'scroll-swallowed': { defect: '<Swallow swallows={true} />', valid: '<Swallow swallows={false} />' },
  'short-pinned': { defect: shortPanel('short-panel'), valid: shortPanel('short-panel unpinning') },
}

/** The styles of these pages. */
export const SCROLL_STYLES: string = `
.snap-track { position: relative; }
.snap-band { position: sticky; top: 0; height: 8px; background: #1d4ed8; }
.snap-section { min-height: 100svh; }
.reveal-lead { min-height: 120svh; }
.reveal-panel { min-height: 250svh; opacity: 0; transition: opacity 300ms; }
.reveal-panel.shown { opacity: 1; }
.swallow-scroll { overflow-x: auto; }
.swallow-scroll:focus-visible { outline: 2px solid #1d4ed8; outline-offset: 2px; }
.swallow-scroll table { border-collapse: collapse; }
.swallow-scroll th, .swallow-scroll td { min-width: 8rem; padding: 8px; text-align: start; white-space: nowrap; }
.short-panel { position: sticky; top: 0; display: flex; flex-direction: column; gap: 16px; box-sizing: border-box;
  height: 100vh; padding: 16px; overflow: hidden; background: #ffffff; }
.short-panel h2 { margin: 0; }
.short-card { flex: 0 0 auto; height: 160px; padding: 16px; box-sizing: border-box; background: #dbeafe; }
@media (max-height: 640px) { .short-panel.unpinning { position: static; height: auto; overflow: visible; } }
`
