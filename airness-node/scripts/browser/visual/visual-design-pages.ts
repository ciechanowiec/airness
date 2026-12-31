// The pages of the visual contract that the rules on how a page sets text, numbers and fields judge: running text in
// capitals beside a short label in them, filler nobody replaced, fields that do not say what they collect, a column
// whose digits differ in width, a page whose html and body both clip what runs past its side, and fields whose text
// makes Safari on iOS zoom the page, a select too narrow for the text a finger is shown, a field only its placeholder
// names and one whose label stands in a box of one pixel, a placeholder too faint to read, a link to a section that is
// not there, a dark page that does not say it is dark, a section that opens under a pinned bar, two pages of one title,
// a main picture loaded lazily, a focus ring a contrast theme removes, an emoji used as an icon, running text with its
// lines too close, a heading closer to the text above it than to its own, and a link that pushes the one beside it away
// when it is pointed at.

/** One page's body in both modes, whose defect lies in how it sets text, numbers or fields. */
interface DesignVariant {
  readonly defect: string
  readonly valid: string
}

const NOTICE: string =
  'Every club in the league plays at home on the first Saturday of the month, before the travelling fixtures begin.'

const TROPHY: string = '\u{1F3C6}'

const labelled = (label: string, id: string, attributes: string): string =>
  `<label htmlFor="${id}">${label}</label><input id="${id}" ${attributes} />`

// A 1 drawn narrower than the other digits, as a typeface with proportional figures draws it whatever fonts the
// machine holds.
const NARROW_ONE: string = '<span className="narrow-one">1</span>'

const priceRow = (item: string, price: string): string => `<tr><th scope="row">${item}</th><td>${price}</td></tr>`

const prices = (one: string): string =>
  '<table className="prices"><caption>Prices</caption><thead><tr><th scope="col">Item</th><th scope="col">Price</th></tr>' +
  '</thead><tbody>' +
  priceRow('Bolts', [one, one, '2'].join('')) +
  priceRow('Wire', '408') +
  priceRow('Boards', ['5', one, '0'].join('')) +
  '</tbody></table>'

const sections = (modifier: string): string =>
  `<div className="section-page${modifier}"><div className="section-bar">Club news</div>` +
  '<p><a href="#results">Results of the season</a></p><div className="section-room" />' +
  '<section id="results"><h2>Results</h2><p>The last round ended on Sunday.</p></section>' +
  '<div className="section-room" /></div>'

const chapter = (style: string): string =>
  `<div className="${style}"><p>${NOTICE}</p><h2>Fixtures</h2><p>${NOTICE}</p></div>`

const teams = (style: string): string =>
  `<p className="teams"><a href="/" className="${style}">Rovers</a><a href="/">United</a></p>`

const progress = (style: string): string =>
  '<form className="sign-in" aria-label="Order"><label htmlFor="progress">Progress</label>' +
  `<select id="progress" className="${style}" defaultValue="waiting"><option value="new">New</option>` +
  '<option value="waiting">Waiting for the travelling club</option></select></form>'

const CLUB_LABEL: string = '<label htmlFor="club-home"><span>Club</span></label>'
const CLUB_FIELD: string = '<input id="club-home" autoComplete="off" />'

/** The pages, by their routes. */
export const DESIGN_PAGES: Readonly<Record<string, DesignVariant>> = {
  'uppercase-text': {
    defect: `<p className="shouted">${NOTICE}</p>`,
    valid: `<p className="shouted">Fixtures</p><p>${NOTICE}</p>`,
  },
  'filler-text': { defect: '<p>Lorem ipsum dolor sit amet.</p>', valid: '<p>Home fixtures start in March.</p>' },
  'autofill-missing': {
    defect:
      '<form className="sign-in" aria-label="Contact">' +
      labelled('Email', 'contact-email', 'type="email" name="email"') +
      labelled('Phone', 'home-phone', 'name="homePhone"') +
      labelled('Password', 'secret', 'type="password" name="secret"') +
      '</form>',
    valid:
      '<form className="sign-in" aria-label="Contact">' +
      labelled('Email', 'contact-email', 'type="email" name="email" autoComplete="email"') +
      labelled('Phone of the club', 'home-phone', 'name="homePhone" autoComplete="off"') +
      labelled('Password', 'secret', 'type="password" name="secret" autoComplete="new-password"') +
      '</form>',
  },
  'field-label': {
    defect:
      '<form className="sign-in" aria-label="Club"><input id="club-name" aria-label="Club" placeholder="Club" /></form>',
    valid: `<form className="sign-in" aria-label="Club">${labelled('Club', 'club-name', 'placeholder="Rovers"')}</form>`,
  },
  'placeholder-contrast': {
    defect: `<form className="sign-in" aria-label="Town">${labelled('Town', 'town', 'className="faint" placeholder="Leeds"')}</form>`,
    valid: `<form className="sign-in" aria-label="Town">${labelled('Town', 'town', 'placeholder="Leeds"')}</form>`,
  },
  'dead-link': {
    defect: '<p><a href="#fixture-list">Fixtures of the season</a></p><h2 id="fixtures">Fixtures</h2>',
    valid: '<p><a href="#fixtures">Fixtures of the season</a></p><h2 id="fixtures">Fixtures</h2>',
  },
  'scheme-undeclared': {
    defect: '<p className="midnight">Kick-off is at eight in the evening.</p>',
    valid: '<p className="midnight declared">Kick-off is at eight in the evening.</p>',
  },
  // Both pages pin a bar; repaired, the page leaves room for it above the section a link leads to.
  'section-obscured': {
    defect: sections(''),
    valid: sections(' roomy'),
  },
  'title-repeated': { defect: '<p>Tickets go on sale in May.</p>', valid: '<p>Tickets go on sale in May.</p>' },
  'image-lazy': {
    defect: '<img src="/photo.png" alt="Stadium" loading="lazy" width={160} height={120} />',
    valid: '<img src="/photo.png" alt="Stadium" width={160} height={120} />',
  },
  // A ring of shadow alone; repaired, an outline nobody sees until a contrast theme paints it.
  'focus-forced-colors': {
    defect: '<p><a href="/" className="shadow-ring">Fixtures</a></p>',
    valid: '<p><a href="/" className="shadow-ring outlined-ring">Fixtures</a></p>',
  },
  'emoji-icon': {
    defect: `<p><a href="/">${TROPHY} Fixtures</a></p>`,
    valid: `<p><a href="/">Fixtures</a> won the cup ${TROPHY} last year.</p>`,
  },
  'line-cramped': {
    defect: `<p className="cramped">${NOTICE} ${NOTICE}</p>`,
    valid: `<p>${NOTICE} ${NOTICE}</p>`,
  },
  'heading-detached': { defect: chapter('chapter adrift'), valid: chapter('chapter') },
  'pill-wrapped': {
    defect: '<p><span className="pill squeezed-pill">Awaiting payment</span></p>',
    valid: '<p><span className="pill">Awaiting payment</span></p>',
  },
  // Repaired, the link grows by a transform, which moves nothing beside it.
  'hover-shift': { defect: teams('widens'), valid: teams('swells') },
  'digits-misaligned': { defect: prices(NARROW_ONE), valid: prices('1') },
  'overflow-concealed': {
    defect: '<p className="conceals">What runs past the side is cut off.</p>',
    valid: '<p className="conceals-once">What runs past the side is measured.</p>',
  },
  // Repaired, one field sets 16px everywhere and the other only for Safari on iOS while it has focus, as a component
  // library does.
  'field-zoom': {
    defect: `<form className="sign-in" aria-label="Search">${labelled('Club', 'club', 'className="small-field"')}</form>`,
    valid:
      `<form className="sign-in" aria-label="Search">${labelled('Club', 'club', '')}` +
      labelled('Town', 'town', 'className="small-field raised-field"') +
      '</form>',
  },
  // Both selects are wide enough for the text a mouse is shown; repaired, the select grows with it under a finger.
  'select-clipped': {
    defect: progress('progress'),
    valid: progress('progress roomy-progress'),
  },
  // The label is there and as large as any, in a box that shows a pixel of it.
  'field-label-hidden': {
    defect: `<form className="sign-in" aria-label="Club"><div className="pixel-box">${CLUB_LABEL}</div>${CLUB_FIELD}</form>`,
    valid: `<form className="sign-in" aria-label="Club"><div>${CLUB_LABEL}</div>${CLUB_FIELD}</form>`,
  },
}

/** The styles of the pages. */
export const DESIGN_STYLES: string = `
input { font-size: 1rem; }
:where(p) { line-height: 1.5; }
.shouted { text-transform: uppercase; }
.prices th, .prices td { padding: 8px; text-align: start; }
.narrow-one { letter-spacing: -2px; }
html:has(.conceals), body:has(.conceals), body:has(.conceals-once) { overflow-x: clip; }
input::placeholder { color: #4b5563; opacity: 1; }
.faint::placeholder { color: #c0c4cc; }
html:has(.midnight), body:has(.midnight) { background: #10131a; color: #f4f5f7; }
html:has(.midnight.declared) { color-scheme: dark; }
.section-bar { position: sticky; top: 0; z-index: 1; height: 72px; background: #ffffff; }
.section-room { height: 1200px; }
html:has(.section-page.roomy) { scroll-padding-top: 88px; }
.shadow-ring:focus-visible { outline: none; box-shadow: 0 0 0 3px #1d4ed8; }
.outlined-ring:focus-visible { outline: 2px solid transparent; }
html:has(dialog:modal), html:has([aria-modal="true"]) { overflow: hidden; }
html:has(.tour.scrolls-behind) { overflow: visible; }
.cramped { line-height: 1.1; }
.chapter p { margin: 0; }
.chapter h2 { margin: 40px 0 12px; }
.chapter.adrift h2 { margin: 4px 0 40px; }
.pill { display: inline-block; padding: 4px 12px; border-radius: 9999px; background: #e0e7ff; color: #1e1b4b; }
.squeezed-pill { width: 100px; }
.teams { display: flex; gap: 16px; }
@media (hover: hover) { .widens:hover { padding-inline: 24px; } .swells:hover { transform: scale(1.05); } }
.progress { width: 220px; min-height: 44px; font-size: 13px; }
@media (pointer: coarse) { .progress { font-size: 16px; } .roomy-progress { width: 300px; } }
.pixel-box { position: absolute; width: 1px; height: 1px; overflow: hidden; }
.small-field { font-size: 0.875rem; }
@media (pointer: coarse) { @supports (-webkit-touch-callout: none) { .raised-field:focus { font-size: 1rem; } } }
`
