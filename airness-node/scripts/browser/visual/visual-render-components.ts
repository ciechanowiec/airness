// The visual fixture's pages that only what a page draws, and how it draws it again, shows to be wrong: text
// wrapped line by line, controls carrying no text that blend into their ground, controls that answer a mouse
// and ignore a finger, effects computed again on every frame, layers that hold more memory than the page
// shows, and a scroll that has every element's style computed again, beside a page under `:has()` rules that
// must not be taken for one. Each page renders the same markup in both modes; the defect is only in how it is
// drawn or answers.

/** A fixture page's body with its defect, and the same markup repaired. */
interface RenderVariant {
  readonly defect: string
  readonly valid: string
}

/**
 * A photo gallery on a pale ground. Its Previous and Next buttons carry an icon and no text, and a marker
 * button is drawn as a white disc with a ring. With `pale` set, the icons' strokes and the ring are too light
 * to stand out from the ground; repaired, the icons are dark and the pale ring gains a dark outer ring. Around
 * them, what must pass in both modes: a text button, a native checkbox and a link drawn as a dark icon.
 */
const GALLERY: string = [
  "'use client'",
  "import { useState } from 'react'",
  '',
  "const PHOTOS: readonly string[] = ['Harbour at dawn', 'Orchard in bloom', 'Library stairs', 'Winter field']",
  '',
  'export function Gallery({ pale }: { pale: boolean }): React.JSX.Element {',
  '  const [index, setIndex] = useState(0)',
  '  const [isMarked, setMarked] = useState(false)',
  '  const [isOpen, setOpen] = useState(false)',
  "  const stroke: string = pale ? '#cbd5e1' : '#1f2937'",
  '  const step = (by: number): void => setIndex((index + by + PHOTOS.length) % PHOTOS.length)',
  '  return (',
  '    <div className="gallery">',
  '      <p>{PHOTOS[index]}</p>',
  '      <div className="gallery-controls">',
  '        <button type="button" className="icon-button" aria-label="Previous photo" onClick={(): void => step(-1)}>',
  '          <svg viewBox="0 0 24 24" width="24" height="24" aria-hidden="true">',
  '            <path d="M15 5l-7 7 7 7" fill="none" stroke={stroke} strokeWidth="3" />',
  '          </svg>',
  '        </button>',
  '        <button type="button" className="icon-button" aria-label="Next photo" onClick={(): void => step(1)}>',
  '          <svg viewBox="0 0 24 24" width="24" height="24" aria-hidden="true">',
  '            <path d="M9 5l7 7-7 7" fill="none" stroke={stroke} strokeWidth="3" />',
  '          </svg>',
  '        </button>',
  '        <button',
  '          type="button"',
  "          className={pale ? 'marker marker-pale' : 'marker marker-ringed'}",
  '          aria-label="Mark this photo"',
  '          onClick={(): void => setMarked(!isMarked)}',
  '        />',
  '      </div>',
  "      <p>{isMarked ? 'This photo is marked.' : 'No photo is marked.'}</p>",
  '      <button type="button" className="album-button" onClick={(): void => setOpen(!isOpen)}>Open the album</button>',
  "      <p>{isOpen ? 'The album is open.' : 'The album is closed.'}</p>",
  '      <label className="captions"><input type="checkbox" name="captions" /> Show captions</label>',
  '      <a href="/" className="icon-link" aria-label="Back to the contract">',
  '        <svg viewBox="0 0 24 24" width="24" height="24" aria-hidden="true">',
  '          <path d="M4 12l8-8 8 8M7 10v10h10V10" fill="none" stroke="#1f2937" strokeWidth="3" />',
  '        </svg>',
  '      </a>',
  '    </div>',
  '  )',
  '}',
  '',
].join('\n')

/**
 * Colour swatches, each a button. With `touch` unset, one answers only a pointer that is a mouse and another
 * only where the device can hover, so both work for a mouse and do nothing for a finger; repaired, both answer
 * any pointer. Around them, what must pass in both modes: a swatch that answers every pointer, and one no
 * script answers at all, which a finger and a mouse find equally idle.
 */
const SWATCHES: string = [
  "'use client'",
  "import { useState } from 'react'",
  '',
  'export function Swatches({ touch }: { touch: boolean }): React.JSX.Element {',
  "  const [picked, setPicked] = useState('none')",
  '  const pickByPointer = (event: React.PointerEvent<HTMLButtonElement>): void => {',
  "    if (touch || event.pointerType === 'mouse') {",
  "      setPicked('moss')",
  '    }',
  '  }',
  '  const pickWhereHovering = (): void => {',
  "    if (touch || window.matchMedia('(hover: hover)').matches) {",
  "      setPicked('clay')",
  '    }',
  '  }',
  '  return (',
  '    <div className="swatches">',
  '      <p>Picked colour: {picked}</p>',
  '      <button type="button" className="swatch swatch-moss" onPointerUp={pickByPointer}>Moss</button>',
  '      <button type="button" className="swatch swatch-clay" onClick={pickWhereHovering}>Clay</button>',
  '      <button type="button" className="swatch swatch-slate" onClick={(): void => setPicked(\'slate\')}>Slate</button>',
  '      <button type="button" className="swatch swatch-sand">Sand</button>',
  '    </div>',
  '  )',
  '}',
  '',
].join('\n')

const NOTICE: string =
  'The reading room opens at nine and closes at six. Bring your card to borrow up to five books, and return ' +
  'them within three weeks so that other readers may enjoy them too.'

// Enough lanterns, each two fifths of a viewport tall in two columns, to fill the field's four viewports.
const LANTERNS: number = 18

// A lantern, its glass filling it.
const LANTERN: string = '<span className="lantern"><span className="lantern-glass" /></span>'

/**
 * A long ledger under a title bar that marks itself once the page has scrolled, and a badge beside the entries
 * that turns blue then. With `onRoot` set, the mark is a custom property on the document's root, which every
 * element inherits, so the browser computes every element's style again when it changes; repaired, the title bar
 * carries the mark itself and the badge reads it through a sibling selector, so only the badge is computed again.
 */
const LEDGER: string = [
  "'use client'",
  "import { useEffect, useRef } from 'react'",
  '',
  'const ENTRIES: readonly string[] = Array.from(',
  '  { length: 600 },',
  '  (_unused: unknown, index: number): string => String(index + 1),',
  ')',
  '',
  'export function Ledger({ onRoot }: { onRoot: boolean }): React.JSX.Element {',
  '  const title = useRef<HTMLParagraphElement>(null)',
  '  useEffect((): (() => void) => {',
  '    const mark = (): void => {',
  '      const isScrolled: boolean = window.scrollY > 0',
  '      if (onRoot) {',
  "        document.documentElement.style.setProperty('--ledger-tone', isScrolled ? '#1d4ed8' : '#0f766e')",
  '      } else {',
  "        title.current?.toggleAttribute('data-scrolled', isScrolled)",
  '      }',
  '    }',
  "    window.addEventListener('scroll', mark, { passive: true })",
  '    return (): void => {',
  "      window.removeEventListener('scroll', mark)",
  '    }',
  '  }, [onRoot])',
  '  return (',
  '    <div className="ledger">',
  '      <p ref={title} className="ledger-title">Ledger</p>',
  '      <div className="ledger-body">',
  `        <span className={onRoot ? 'ledger-badge ledger-badge-root' : 'ledger-badge'} aria-hidden="true" />`,
  '        <ol>',
  '          {ENTRIES.map((entry: string): React.JSX.Element => (',
  '            <li key={entry}>Entry {entry}</li>',
  '          ))}',
  '        </ol>',
  '      </div>',
  '    </div>',
  '  )',
  '}',
  '',
].join('\n')

/**
 * A long shelf of volumes, drawn at the end of the document's body once the page has mounted, as a drawer or a
 * tray a page portals there is, so it is the body's last element. The stylesheet reads state through `:has()` on
 * the root and on the shelf, as a component library's theme, fold and switch rules do, although the page renders
 * none of the controls they ask about. Nothing changes as the page scrolls, so it passes in both modes. An element
 * added after the shelf has Chromium compute the style of the whole shelf again, so a layer probe added while the
 * pass traces the scroll would be counted as a whole-document restyle the page never made.
 */
const SHELF: string = [
  "'use client'",
  "import { useEffect, useState } from 'react'",
  "import { createPortal } from 'react-dom'",
  '',
  'const VOLUMES: readonly string[] = Array.from(',
  '  { length: 400 },',
  '  (_unused: unknown, index: number): string => String(index + 1),',
  ')',
  '',
  'export function Shelf(): React.JSX.Element {',
  '  const [isShelved, setShelved] = useState(false)',
  '  useEffect((): (() => void) => {',
  '    // A turn later, so the shelf follows what the framework appends to the body as the page mounts.',
  '    const timer = setTimeout((): void => {',
  '      setShelved(true)',
  '    }, 0)',
  '    return (): void => clearTimeout(timer)',
  '  }, [])',
  '  return (',
  '    <>',
  '      <p>The shelf lists every volume.</p>',
  '      {isShelved &&',
  '        createPortal(',
  '          <section className="shelf" aria-label="Shelf">',
  '            <ol className="shelf-volumes">',
  '              {VOLUMES.map((volume: string): React.JSX.Element => (',
  '                <li key={volume}>Volume {volume}</li>',
  '              ))}',
  '            </ol>',
  '          </section>,',
  '          document.body,',
  '        )}',
  '    </>',
  '  )',
  '}',
  '',
].join('\n')

/**
 * Two framed panels, each casting a shadow: a band a script reveals by its clip path on every frame, as a page that
 * opens a window on its content as it scrolls does, and a chart drawn on a canvas. With `isShadowFiltered`, each
 * frame casts its shadow through a `drop-shadow()` filter over what it holds; repaired, the shadow is a box shadow on
 * a shape of its own beneath the panel. The band holds still for a visitor who asks for reduced motion.
 */
const SHADOWED_PANELS: string = [
  "'use client'",
  "import { useEffect, useRef } from 'react'",
  '',
  'const SWING_MS: number = 400',
  '',
  'export function ShadowedPanels({ isShadowFiltered }: { isShadowFiltered: boolean }): React.JSX.Element {',
  '  const band = useRef<HTMLDivElement>(null)',
  '  const chart = useRef<HTMLCanvasElement>(null)',
  '  useEffect((): (() => void) => {',
  "    const context = chart.current?.getContext('2d')",
  '    if (context !== null && context !== undefined) {',
  "      context.fillStyle = '#0f766e'",
  '      context.fillRect(16, 40, 40, 64)',
  '      context.fillRect(72, 16, 40, 88)',
  '      context.fillRect(128, 64, 40, 40)',
  '    }',
  "    if (!matchMedia('(prefers-reduced-motion: no-preference)').matches) {",
  '      return (): void => undefined',
  '    }',
  '    const state = { frame: 0 }',
  '    const step = (time: number): void => {',
  '      const inset: number = 10 + 10 * Math.sin(time / SWING_MS)',
  "      band.current?.style.setProperty('clip-path', 'inset(' + inset.toFixed(1) + '% 0%)')",
  '      state.frame = requestAnimationFrame(step)',
  '    }',
  '    state.frame = requestAnimationFrame(step)',
  '    return (): void => cancelAnimationFrame(state.frame)',
  '  }, [])',
  "  const shadow: string = isShadowFiltered ? ' shadowed' : ' backed'",
  '  return (',
  '    <div className="panels">',
  "      <div className={'reveal-frame' + shadow}>",
  '        {isShadowFiltered ? null : <div className="panel-shadow" />}',
  '        <div ref={band} className="reveal-band" />',
  '      </div>',
  "      <div className={'chart-frame' + shadow}>",
  '        {isShadowFiltered ? null : <div className="panel-shadow" />}',
  '        <canvas ref={chart} width={200} height={120} aria-label="Visitors by day" role="img" />',
  '      </div>',
  '    </div>',
  '  )',
  '}',
  '',
].join('\n')

// The notes of a release, each a heading and a line.
const RELEASE_NOTE: string = '<h2>Release notes</h2><p>Reports can now be exported to a spreadsheet.</p>'
const KNOWN_ISSUE: string = '<h2>Known issues</h2><p>Large exports may take a minute to start.</p>'

/** The client components these pages render, by the name a page imports each under. */
export const RENDER_COMPONENTS: Readonly<Record<string, string>> = {
  Gallery: GALLERY,
  Swatches: SWATCHES,
  Ledger: LEDGER,
  Shelf: SHELF,
  ShadowedPanels: SHADOWED_PANELS,
}

/** Each page's body in both modes, by its route. */
export const RENDER_PAGES: Readonly<Record<string, RenderVariant>> = {
  // A notice set over several lines. The defect breaks each line as late as it can, which `text-wrap: wrap`
  // spells by resetting the style the page inherits; repaired, the notice weighs its last lines.
  'text-wrap': {
    defect: `<p className="notice notice-ragged">${NOTICE}</p>`,
    valid: `<p className="notice">${NOTICE}</p>`,
  },
  'graphic-contrast': { defect: '<Gallery pale={true} />', valid: '<Gallery pale={false} />' },
  'tap-ignored': { defect: '<Swatches touch={false} />', valid: '<Swatches touch={true} />' },
  // An aurora banner and its companions. The defect blurs or frosts a box with something sliding inside it,
  // masks one with something inside it that is laid out again as it moves, animates a glow's own filter, and casts
  // a shadow through a filter over a band a script clips on every frame and over a canvas; repaired, the same boxes
  // draw their effect as a still gradient or a plain tint, the glow keeps its blur still, and each shadow is a box
  // shadow on a shape of its own.
  'filter-in-motion': {
    defect:
      '<div className="aurora aurora-blurred"><span className="drifter" /></div>' +
      '<div className="pane pane-frosted"><span className="drifter" /></div>' +
      '<div className="pane pane-veiled"><span className="drifter drifter-wandering" /></div>' +
      '<div className="glow glow-pulsing" />' +
      '<ShadowedPanels isShadowFiltered={true} />',
    valid:
      '<div className="aurora aurora-painted"><span className="drifter" /></div>' +
      '<div className="pane pane-tinted"><span className="drifter" /></div>' +
      '<div className="pane pane-tinted"><span className="drifter" /></div>' +
      '<div className="glow glow-still" />' +
      '<ShadowedPanels isShadowFiltered={false} />',
  },
  // A lantern field four viewports tall on a dark ground. The defect promotes the field, every lantern and
  // every lantern's glass to a layer of its own, three layers deep over what is shown; repaired, nothing in it
  // asks for a layer.
  'layer-area': {
    defect: `<div className="lantern-field lantern-promoted">${LANTERN.repeat(LANTERNS)}</div>`,
    valid: `<div className="lantern-field">${LANTERN.repeat(LANTERNS)}</div>`,
  },
  // A ledger whose title bar marks the scrolled page. The defect sets the mark as a custom property on the root;
  // repaired, the title bar carries it and only the badge that reads it changes.
  'document-restyle': { defect: '<Ledger onRoot={true} />', valid: '<Ledger onRoot={false} />' },
  // A shelf at the end of the body under `:has()` rules, which no scroll changes, so no restyle is the page's.
  'root-has': { defect: '<Shelf />', valid: '<Shelf />' },
  // Two notes of a release. The defect leaves one drawn through a perspective tipped back by a fifth of a degree
  // and scales the other by a fifth of a percent, which a reader sees only as soft text; repaired, both notes are
  // drawn with no transform, beside a stamp turned far enough to see and a line centred by a translation.
  'text-resampled': {
    defect:
      `<article className="note note-tipped">${RELEASE_NOTE}</article>` +
      `<article className="note note-swollen">${KNOWN_ISSUE}</article>`,
    valid:
      `<article className="note">${RELEASE_NOTE}</article>` +
      `<article className="note">${KNOWN_ISSUE}</article>` +
      '<p className="stamp">New</p>' +
      '<p className="centred">Notes for every release.</p>',
  },
}

/** The styles of these pages. */
export const RENDER_STYLES: string = `
.notice { max-width: 22rem; }
.notice-ragged { text-wrap: wrap; }
.gallery { display: flex; flex-direction: column; gap: 12px; padding: 16px; background: #f3f4f6; }
.gallery-controls { display: flex; gap: 16px; align-items: center; }
.icon-button { display: inline-flex; align-items: center; justify-content: center; width: 48px; height: 48px;
  min-width: 0; margin: 0; padding: 0; border: 0; background: transparent; }
.marker { width: 44px; height: 44px; min-width: 0; margin: 0 8px; padding: 0; border: 0; border-radius: 50%;
  background: #ffffff; }
.marker-pale { box-shadow: 0 0 0 3px #b7dfba; }
.marker-ringed { box-shadow: 0 0 0 3px #b7dfba, 0 0 0 5px #14532d; }
.album-button { margin: 0; color: #111827; background: #ffffff; border: 2px solid #111827; }
.captions { display: flex; align-items: center; gap: 8px; }
.icon-link { justify-content: center; }
.swatches { display: flex; flex-direction: column; gap: 12px; }
.swatch { margin: 0; color: #111827; border: 2px solid #111827; }
.swatch-moss { background: #ecfdf5; }
.swatch-clay { background: #fff7ed; }
.swatch-slate { background: #f1f5f9; }
.swatch-sand { background: #fefce8; }
.album-button:focus-visible, .swatch:focus-visible { outline: 3px solid #1d4ed8; outline-offset: 3px; }
.aurora { position: relative; height: 120px; overflow: hidden; }
.aurora-blurred { background: #0f766e; filter: blur(6px); }
.aurora-painted { background: radial-gradient(circle at 30% 40%, #5eead4, #0f766e 70%); }
.pane { position: relative; width: 200px; height: 100px; overflow: hidden; background: rgb(255 255 255 / 60%); }
.pane-frosted { backdrop-filter: blur(8px); }
.pane-veiled { mask-image: linear-gradient(to bottom, black 40%, transparent); }
.drifter { position: absolute; top: 20px; left: 20px; width: 24px; height: 24px; background: #134e4a; }
.glow { width: 120px; height: 120px; background: #f59e0b; filter: blur(4px); }
.panels { display: flex; flex-direction: column; gap: 24px; }
.reveal-frame, .chart-frame { position: relative; width: 200px; height: 120px; }
.shadowed { filter: drop-shadow(0 8px 12px rgb(3 15 45 / 20%)); }
.panel-shadow { position: absolute; inset: 0; box-shadow: 0 8px 24px rgb(3 15 45 / 20%); }
.reveal-band { position: relative; height: 100%; background: #134e4a; }
.chart-frame canvas { position: relative; display: block; background: #ffffff; }
.lantern-field { display: grid; grid-template-columns: 1fr 1fr; gap: 8px; height: 400svh; background: #1e293b; }
.lantern { display: block; height: 40svh; background: #fde68a; }
.lantern-glass { display: block; height: 100%; background: #fbbf24; }
.lantern-promoted, .lantern-promoted .lantern, .lantern-promoted .lantern-glass { will-change: transform; }
.ledger-title { position: sticky; top: 0; margin: 0; padding: 8px 0; background: #ffffff; }
.ledger-body { display: flex; gap: 16px; align-items: flex-start; }
.ledger-badge { position: sticky; top: 48px; flex: none; width: 48px; height: 48px; background: #0f766e; }
.ledger-badge-root { background: var(--ledger-tone, #0f766e); }
.ledger-title[data-scrolled] ~ .ledger-body .ledger-badge { background: #1d4ed8; }
:root:has(.shelf-dark:checked) { --shelf-ground: #f1f5f9; }
.shelf { padding: 0 2rem 2rem; background: var(--shelf-ground, #ffffff); }
.shelf:has(.shelf-fold:checked) .shelf-volumes { display: none; }
.shelf-switch:has(:checked) > :nth-child(2) { translate: 100% 0; }
.note { max-width: 20rem; margin: 16px; padding: 16px; background: #ffffff; border: 1px solid #1f2937; }
.note-tipped { transform: perspective(1000px) rotateX(0.2deg); }
.note-swollen { scale: 1.002; }
.stamp { display: inline-block; margin: 16px; padding: 4px 8px; color: #ffffff; background: #1f2937;
  rotate: -6deg; }
.centred { position: relative; left: 50%; width: 12rem; margin: 0; translate: -50% 0; }
@keyframes drift { from { transform: translateX(0); } to { transform: translateX(120px); } }
@keyframes wander { from { left: 20px; } to { left: 140px; } }
@keyframes pulse { from { filter: blur(2px); } to { filter: blur(10px); } }
@media (prefers-reduced-motion: no-preference) {
  .drifter { animation: drift 3s linear infinite alternate; }
  .drifter-wandering { animation: wander 3s linear infinite alternate; }
  .glow-pulsing { animation: pulse 2s linear infinite alternate; }
}
`
