// The pages of the visual fixture that the obscured-focus rule judges (WCAG 2.4.12): a fixed header over the
// whole of a short link and over the top of a tall one, and the same pages with their content clear of it; and a
// pinned panel that a later panel scrolls over, whose link only Shift+Tab from below reaches under the later one.

/**
 * A page whose fixed header covers its link in the defect mode and clears it in the valid one.
 * @param mode which form to render.
 * @param link the focusable link the page holds.
 * @returns the page module's source.
 */
const pinnedModule = (mode: 'defects' | 'valid', link: string): string =>
  [
    'export default function Page(): React.JSX.Element {',
    '  return <>',
    '    <header className="pinned">Pinned bar</header>',
    `    <main className="${mode === 'defects' ? 'under' : 'clear'}">`,
    `      ${link}<h1>Focus obscured</h1></main>`,
    '  </>',
    '}',
    '',
  ].join('\n')

/** Each obscured-focus page's link, by its route. */
const PINNED_PAGES: Readonly<Record<string, string>> = {
  'focus-obscured': '<a href="/">Hidden link</a>',
  'focus-partly-obscured': '<a href="/" className="tall-link">Half-hidden link</a>',
}

/** The fixed header and the offsets that put it over the link or clear of it. */
export const PINNED_STYLES: string = `
.pinned { position: fixed; top: 0; left: 0; right: 0; height: 120px; background: #ffffff; color: #111827; }
.under { padding-top: 16px; }
.clear { padding-top: 140px; }
.tall-link { padding: 140px 0 24px; }
.panel { display: flex; flex-direction: column; justify-content: flex-end; gap: 16px; box-sizing: border-box;
  min-height: 100svh; padding: 16px; background: #ecfdf5; }
.panel-pinned { position: sticky; top: 0; }
.panel-over { position: relative; z-index: 1; justify-content: flex-start; background: #ffffff; }
`

/** The route of the page whose pinned panel a later panel scrolls over. */
const STACKED_ROUTE: string = 'focus-obscured-backwards'

/**
 * Two panels a screen tall, the second drawn over the first as it scrolls up. In the defect mode the first is
 * pinned, so at the page's end it lies under the second with its link still in the viewport, where the browser
 * does not scroll to it; repaired, it scrolls away with the page and the browser brings its link back.
 * @param mode which form to render.
 * @returns the page module's source.
 */
const stackedModule = (mode: 'defects' | 'valid'): string =>
  [
    'export default function Page(): React.JSX.Element {',
    '  return <main>',
    '    <h1>Stacked panels</h1>',
    `    <section className="${mode === 'defects' ? 'panel panel-pinned' : 'panel'}" aria-label="First panel">`,
    '      <p>The first panel ends in its link.</p><a href="/">Pinned link</a></section>',
    '    <section className="panel panel-over" aria-label="Second panel">',
    '      <a href="/">Later link</a><p>The second panel opens with its link.</p></section>',
    '  </main>',
    '}',
    '',
  ].join('\n')

/** The route of every obscured-focus page. */
export const FOCUS_ROUTES: readonly string[] = [...Object.keys(PINNED_PAGES), STACKED_ROUTE]

/**
 * The source of every obscured-focus page, by its route.
 * @param mode which form to render.
 * @returns each page module's source.
 */
export const focusModules = (mode: 'defects' | 'valid'): Readonly<Record<string, string>> => ({
  ...Object.fromEntries(
    Object.entries(PINNED_PAGES).map(([route, link]: readonly [string, string]): readonly [string, string] => [
      route,
      pinnedModule(mode, link),
    ]),
  ),
  [STACKED_ROUTE]: stackedModule(mode),
})
