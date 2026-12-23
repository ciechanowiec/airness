// The pages of the visual contract that the rules on how a page sets text, numbers and fields judge: running text in
// capitals beside a short label in them, filler nobody replaced, fields that do not say what they collect, a column
// whose digits differ in width, a page whose html and body both clip what runs past its side, and fields whose text
// makes Safari on iOS zoom the page.

/** One page's body in both modes, whose defect lies in how it sets text, numbers or fields. */
interface DesignVariant {
  readonly defect: string
  readonly valid: string
}

const NOTICE: string =
  'Every club in the league plays at home on the first Saturday of the month, before the travelling fixtures begin.'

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
}

/** The styles of the pages. */
export const DESIGN_STYLES: string = `
input { font-size: 1rem; }
.shouted { text-transform: uppercase; }
.prices th, .prices td { padding: 8px; text-align: start; }
.narrow-one { letter-spacing: -2px; }
html:has(.conceals), body:has(.conceals), body:has(.conceals-once) { overflow-x: clip; }
.small-field { font-size: 0.875rem; }
@media (pointer: coarse) { @supports (-webkit-touch-callout: none) { .raised-field:focus { font-size: 1rem; } } }
`
