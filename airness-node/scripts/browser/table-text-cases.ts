// The table cells, and the few lines and labels outside a table, the rules over text and controls are proved on in every pinned
// engine: each case that holds a defect beside the look-alikes that must stay silent. The names are invented.

import type { PlantedCase } from '#browser/planted-cases'

const WORD_BROKEN: readonly string[] = ['word-broken']

// A table of fixed layout whose first column is as wide as asked and breaks words that do not fit.
const narrow = (width: string, cell: string, style: string = 'overflow-wrap: anywhere'): string =>
  `<table class="fixed"><colgroup><col style="width: ${width}"><col></colgroup>` +
  `<tbody><tr><td style="${style}">${cell}</td><td>Paid</td></tr></tbody></table>`

const BROKEN_WORDS: readonly PlantedCase[] = [
  { name: 'a name two letters to a line', body: narrow('24px', 'Wierzbicki'), rules: WORD_BROKEN },
  { name: 'break-word', body: narrow('40px', 'Anna Lindqvist', 'overflow-wrap: break-word'), rules: WORD_BROKEN },
  { name: 'break-all', body: narrow('60px', 'Reservation confirmed', 'word-break: break-all'), rules: WORD_BROKEN },
  { name: 'a word a sentence ends with', body: narrow('50px', 'Sent, confirmed.'), rules: WORD_BROKEN },
  { name: 'a word in an inline element', body: narrow('40px', '<strong>Lindqvist</strong>'), rules: WORD_BROKEN },
  { name: 'a word in a block of the cell', body: narrow('40px', '<div><p>Lindqvist</p></div>'), rules: WORD_BROKEN },
  {
    name: 'a column header',
    body:
      '<table class="fixed"><thead><tr><th style="width: 40px; overflow-wrap: anywhere">Customer</th>' +
      '<th>State</th></tr></thead></table>',
    rules: WORD_BROKEN,
  },
  {
    name: 'an ARIA grid cell',
    body:
      '<div role="grid"><div role="row"><div role="gridcell" style="width: 40px; overflow-wrap: anywhere">' +
      'Lindqvist</div></div></div>',
    rules: WORD_BROKEN,
  },
  { name: 'a Greek word', body: narrow('40px', 'Παπαδόπουλος'), rules: WORD_BROKEN },
  { name: 'a Cyrillic word', body: narrow('40px', 'Александрова'), rules: WORD_BROKEN },
  { name: 'a decomposed word', body: narrow('40px', 'Zażółcony'.normalize('NFD')), rules: WORD_BROKEN },
  {
    name: 'a first letter set larger',
    body: narrow('40px', '<p class="initial">Lindqvist</p>'),
    rules: WORD_BROKEN,
  },
]

// An event of a list whose name keeps only the width its neighbours leave it.
const squeezed = (width: string, name: string): string =>
  `<ul class="events"><li><span style="width: ${width}; overflow-wrap: anywhere">${name}</span><b>Hall one</b></li></ul>`

const SQUEEZED_WORDS: readonly PlantedCase[] = [
  { name: 'a name in a list a letter to a line', body: squeezed('10px', 'Conference'), rules: WORD_BROKEN },
  { name: 'a linked name in a list', body: squeezed('14px', '<a href="/e">Conference</a>'), rules: WORD_BROKEN },
  { name: 'a name in a list broken once', body: squeezed('56px', 'Conference'), rules: [] },
  { name: 'whole words in a list', body: squeezed('90px', 'Annual conference'), rules: [] },
]

const LEADING_BREAK: readonly string[] = ['leading-break']

// A cell that keeps the line breaks of the note it holds, beside one that does not.
const kept = (note: string, style: string = 'white-space: pre-line'): string =>
  `<table><tbody><tr><td style="${style}">${note}</td><td>Paid</td></tr></tbody></table>`

const LINE_BREAKS: readonly PlantedCase[] = [
  { name: 'an element on the line below the tag', body: kept('\n  <span>Two rooms</span>'), rules: LEADING_BREAK },
  { name: 'text on the line below the tag', body: kept('\n  Two rooms\n'), rules: LEADING_BREAK },
  {
    name: 'a note in the cell',
    body: kept('<div style="white-space: pre-wrap">\n  Two rooms</div>', ''),
    rules: LEADING_BREAK,
  },
  { name: 'a note of two lines', body: kept('Two rooms\nand a hall'), rules: [] },
  { name: 'a line break the style drops', body: kept('\n  <span>Two rooms</span>\n', ''), rules: [] },
  { name: 'a note outside a table', body: '<p style="white-space: pre-line">\n  Two rooms</p>', rules: [] },
]

const CLIPPED: readonly string[] = ['clipped-text']

const TRUNCATIONS: readonly PlantedCase[] = [
  {
    name: 'a second line clipped away',
    body: narrow('60px', '<div style="height: 18px; line-height: 18px; overflow: hidden">Reservation</div>'),
    rules: CLIPPED,
  },
  {
    name: 'a clamped name of two lines',
    body: '<p class="clamped" style="width: 90px">Annual conference of the guild</p>',
    rules: CLIPPED,
  },
  {
    name: 'a clamped name that fits its tight line',
    body: '<p class="clamped" style="width: 300px">Conference</p>',
    rules: [],
  },
  {
    name: 'an ellipsis on a name that fits its tight line',
    body: '<p class="ellipsis" style="width: 300px">Conference</p>',
    rules: [],
  },
]

const PILL_WRAPPED: readonly string[] = ['pill-wrapped']

// A tinted label with round ends, as wide as asked.
const pill = (width: string, text: string, style: string = ''): string =>
  `<p><span class="pill" style="width: ${width}; ${style}">${text}</span></p>`

const PILLS: readonly PlantedCase[] = [
  { name: 'a pill of two lines', body: pill('90px', 'Awaiting payment'), rules: PILL_WRAPPED },
  { name: 'a pill of a percentage', body: pill('90px', 'Awaiting payment', 'border-radius: 50%'), rules: PILL_WRAPPED },
  {
    name: 'a pill of a frame',
    body: pill('90px', 'Awaiting payment', 'background: none; border: 1px solid'),
    rules: PILL_WRAPPED,
  },
  {
    name: 'a pill round on one line alone',
    body: pill('90px', 'Awaiting payment', 'border-radius: 16px'),
    rules: PILL_WRAPPED,
  },
  {
    name: 'a pill around a sentence',
    body: pill('220px', 'The invoice waits for the payment of the guest'),
    rules: PILL_WRAPPED,
  },
  { name: 'a pill of one line', body: pill('180px', 'Awaiting payment'), rules: [] },
  { name: 'a label of small corners', body: pill('90px', 'Awaiting payment', 'border-radius: 6px'), rules: [] },
  {
    name: 'a speech bubble',
    body: pill('220px', 'The invoice waits for the payment of the guest', 'border-radius: 16px'),
    rules: [],
  },
  { name: 'a pill of a written break', body: pill('140px', '12<br>December'), rules: [] },
  { name: 'a linked pill', body: `<a href="/e">${pill('90px', 'Awaiting payment')}</a>`, rules: [] },
  {
    name: 'a round button of two lines',
    body: '<button type="button" class="pill" style="width: 90px">Await payment</button>',
    rules: [],
  },
  { name: 'a name above a role', body: pill('140px', '<b class="row">Anna</b><i class="row">Host</i>'), rules: [] },
]

const WHOLE_WORDS: readonly PlantedCase[] = [
  { name: 'whole words over several lines', body: narrow('90px', 'Anna Maria Lindqvist') },
  { name: 'one line in a wide column', body: narrow('200px', 'Wierzbicki') },
  { name: 'a first letter set larger on one line', body: narrow('200px', '<p class="initial">Lindqvist</p>') },
  { name: 'a floated first letter', body: narrow('200px', '<p class="drop">Lindqvist</p>') },
  { name: 'a word of two elements', body: narrow('200px', '<b>Lind</b><span style="font-size: 20px">qvist</span>') },
  { name: 'right-to-left text on one line', body: narrow('200px', 'Anna לינדקוויסט Lind') },
  { name: 'a fallback font inside a word', body: narrow('200px', 'Lindqviṣ̌t') },
  { name: 'an address', body: narrow('60px', 'anna.lindqvist@example.com') },
  { name: 'an address set over elements', body: narrow('60px', 'annalindqvist<b>@example.com</b>') },
  { name: 'a web address', body: narrow('60px', 'https://example.com/reservations/confirmed') },
  { name: 'an identifier', body: narrow('60px', 'reservation_confirmed') },
  { name: 'an identifier with inner capitals', body: narrow('60px', 'reservationConfirmed') },
  { name: 'a number and its unit', body: narrow('30px', 'INVOICE2100') },
  { name: 'a hyphenated name', body: narrow('60px', 'Lindqvist-Wierzbicka') },
  { name: 'a word longer than any column', body: narrow('90px', 'Donaudampfschifffahrtsgesellschaft') },
  { name: 'a soft hyphen', body: narrow('60px', 'Reser&shy;vation') },
  {
    name: 'automatic hyphenation',
    body: narrow('52px', 'reservation', 'hyphens: auto; -webkit-hyphens: auto; overflow-wrap: anywhere'),
  },
  { name: 'a line break opportunity', body: narrow('60px', 'Reser<wbr>vation') },
  { name: 'Chinese', body: narrow('40px', '预订已经确认了') },
  { name: 'Japanese', body: narrow('40px', '予約が確認されました') },
  { name: 'Korean', body: narrow('40px', '예약이확인되었습니다') },
  { name: 'Thai', body: narrow('50px', 'การจองได้รับการยืนยันแล้ว') },
  { name: 'Khmer', body: narrow('50px', 'ការកក់ត្រូវបានបញ្ជាក់') },
  { name: 'Burmese', body: narrow('50px', 'ကြိုတင်မှာယူမှုအတည်ပြုပြီး') },
  { name: 'code', body: narrow('40px', '<code>reservation</code>') },
  { name: 'preformatted text', body: narrow('40px', 'reservation', 'white-space: pre-wrap; overflow-wrap: anywhere') },
  { name: 'visually hidden text', body: narrow('24px', '<span class="hidden-text">Reservation</span>') },
  { name: 'transparent text', body: narrow('24px', '<span style="opacity: 0">Reservation</span>') },
  { name: 'text hidden from sight', body: narrow('24px', '<span style="visibility: hidden">Reservation</span>') },
  { name: 'vertical writing', body: narrow('90px', '<span class="vertical">Reservation</span>') },
  { name: 'a turned header', body: narrow('40px', '<div style="rotate: 90deg">Reservation</div>') },
  {
    name: 'a broken word outside a table',
    body: '<p style="width: 40px; overflow-wrap: anywhere">Reservation</p>',
  },
  { name: 'words a comment and a tag part', body: narrow('200px', 'Lind<!-- -->qvist, <i>Anna</i>') },
].map((whole: Omit<PlantedCase, 'rules'>): PlantedCase => ({ ...whole, rules: [] }))

const CELL_OVERFLOW: readonly string[] = ['cell-overflow']
const TEXT_OVERLAP: readonly string[] = ['text-overlap']

// A row whose first cell holds the content in a column too narrow for it, beside a cell that holds the neighbour.
const beside = (content: string, neighbour: string, cellStyle: string = ''): string =>
  '<table class="fixed"><colgroup><col style="width: 80px"><col></colgroup>' +
  `<tbody><tr><td style="white-space: nowrap; ${cellStyle}">${content}</td><td>${neighbour}</td></tr></tbody></table>`

const WIDE_BUTTON: string = '<button type="button" class="wide-button">Cancel</button>'

// A photograph of one pixel, drawn wider than its column.
const PHOTO: string =
  '<img alt="Parcel" style="width: 120px; height: 40px; max-width: none" src="data:image/png;base64,' +
  'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==">'

// A board whose first row is too low for its two bookings, so the second is painted beneath the booking of the next row.
const BOARD: string =
  '<table class="fixed board"><tbody><tr><td><div class="low-row"><div class="booking">Lindqvist</div>' +
  '<div class="booking">Wierzbicki</div></div></td></tr>' +
  '<tr><td><div class="booking">Kowalska</div></td></tr></tbody></table>'

const OVER_NEIGHBOURS: readonly PlantedCase[] = [
  { name: 'a button over text', body: beside(WIDE_BUTTON, 'Ready'), rules: CELL_OVERFLOW },
  {
    name: 'an opaque positioned button over text',
    body: beside('<button type="button" class="wide-button" style="position: relative">Cancel</button>', 'Ready'),
    rules: CELL_OVERFLOW,
  },
  {
    name: 'a button over a button',
    body: beside(WIDE_BUTTON, '<button type="button">Pay</button>'),
    rules: CELL_OVERFLOW,
  },
  {
    name: 'a button beneath the side of a badge',
    body: beside(
      '<button type="button" style="width: 90px; text-align: start">Go</button>',
      '<span class="badge" style="padding-left: 24px">Confirmed</span>',
    ),
    rules: CELL_OVERFLOW,
  },
  {
    name: 'a link of one icon beneath the side of a badge',
    body: beside(
      '<a href="#order" class="icon-link"><svg aria-hidden="true" width="16" height="16"></svg></a>',
      '<span class="badge" style="padding-left: 24px">Confirmed</span>',
    ),
    rules: CELL_OVERFLOW,
  },
  {
    name: 'text cut off behind a positioned select',
    body: beside(
      'Lindqvist Wierz',
      '<select style="position: relative; background: #ffffff" aria-label="State"><option>Ready</option></select>',
    ),
    rules: CELL_OVERFLOW,
  },
  { name: 'text over a checkbox', body: beside('Lindqvist Wierz', '<input type="checkbox">'), rules: CELL_OVERFLOW },
  { name: 'a badge over text', body: beside('<span class="badge">Confirmed</span>', 'Ready'), rules: CELL_OVERFLOW },
  { name: 'a photograph over text', body: beside(PHOTO, 'Ready'), rules: CELL_OVERFLOW },
  {
    name: 'a select over text',
    body: beside('<select style="width: 140px" aria-label="State"><option>Ready</option></select>', 'Ready'),
    rules: CELL_OVERFLOW,
  },
  {
    name: 'right-to-left overflow',
    body: `<div dir="rtl">${beside(WIDE_BUTTON, 'Ready')}</div>`,
    rules: CELL_OVERFLOW,
  },
  {
    name: 'the content of a spanning cell past its span',
    body:
      '<table class="fixed"><tbody><tr><td>Anna</td><td>Paid</td><td>Ready</td></tr>' +
      '<tr><td colspan="2"><button type="button" style="width: 260px">Cancel</button></td><td>Ready</td></tr>' +
      '</tbody></table>',
    rules: CELL_OVERFLOW,
  },
  {
    name: 'a grid of ARIA cells',
    body:
      '<div role="grid"><div role="row" style="display: flex"><div role="gridcell" style="width: 80px">' +
      `${WIDE_BUTTON}</div><div role="gridcell" style="width: 120px">Ready</div></div></div>`,
    rules: CELL_OVERFLOW,
  },
  {
    name: 'text over text, which another rule names',
    body: beside('Lindqvist Wierzbicki', 'Ready'),
    rules: TEXT_OVERLAP,
  },
  {
    name: 'a button whose text meets text, which another rule names',
    body: beside('<button type="button">Cancel the whole order</button>', 'Ready'),
    rules: TEXT_OVERLAP,
  },
  { name: 'a booking hidden beneath the next row', body: BOARD, rules: TEXT_OVERLAP },
]

const APART: readonly PlantedCase[] = [
  {
    name: 'a card laid over the one before it on purpose',
    body:
      '<div class="booking">Lindqvist</div>' +
      '<div class="booking" style="position: relative; z-index: 1; margin-top: -24px">Kowalska</div>',
  },
  { name: 'a button over an empty cell', body: beside(WIDE_BUTTON, '') },
  {
    name: 'a button over the empty side of a cell',
    body: beside(WIDE_BUTTON, '<div style="text-align: right">Ready</div>'),
  },
  {
    name: 'a button over the padding of a cell',
    body: beside(
      '<button type="button" style="width: 86px">Cancel</button>',
      '<div style="padding-left: 12px">Ready</div>',
    ),
  },
  {
    name: 'buttons that fill their cells',
    body: beside(
      '<button type="button" class="filling">Cancel</button>',
      '<button type="button" class="filling">Pay</button>',
    ),
  },
  {
    name: 'a button that draws no box',
    body: beside('<button type="button" class="wide-button ghost">Go</button>', 'Ready'),
  },
  {
    name: 'actions hidden until the row is hovered',
    body: beside('<button type="button" class="wide-button" style="opacity: 0">Cancel</button>', 'Ready'),
  },
  {
    name: 'an invisible button',
    body: beside('<button type="button" class="wide-button" style="visibility: hidden">Cancel</button>', 'Ready'),
  },
  { name: 'a cell that clips', body: beside(WIDE_BUTTON, 'Ready', 'overflow: hidden') },
  {
    name: 'a scroller inside a cell',
    body: beside(`<div style="overflow-x: auto; width: 70px">${WIDE_BUTTON}</div>`, 'Ready'),
  },
  {
    name: 'an open menu laid over the row',
    body: beside('<div style="position: relative">Go<div class="menu">Cancel order</div></div>', 'Ready'),
  },
  {
    name: 'a closed menu',
    body: beside('<div style="position: relative">Go<div class="menu" hidden>Cancel order</div></div>', 'Ready'),
  },
  {
    name: 'an open dialog in a cell',
    body: beside('<dialog open style="margin: 0; top: 10px; left: 20px">Cancel order</dialog>', 'Ready'),
  },
  {
    name: 'a pinned column over scrolled cells',
    body:
      '<div id="scroller" style="overflow-x: auto; width: 200px"><table><tbody><tr>' +
      '<td class="pinned"><span class="badge">Confirmed</span></td>' +
      '<td><button type="button" style="width: 300px; text-align: left">Cancel</button></td><td>Ready</td>' +
      '</tr></tbody></table></div><script>document.querySelector("#scroller").scrollLeft = 60</script>',
  },
  {
    name: 'a neighbour that covers what runs into it',
    body:
      '<table class="fixed"><colgroup><col style="width: 80px"><col></colgroup><tbody><tr>' +
      `<td>${WIDE_BUTTON}</td><td style="position: relative; background: #ffffff">Ready</td></tr></tbody></table>`,
  },
  {
    name: 'spanning cells filled by their content',
    body:
      '<table class="fixed"><tbody><tr><td>Anna</td><td>Paid</td><td>Ready</td></tr>' +
      '<tr><td colspan="2"><button type="button" style="width: 100%">Cancel</button></td><td>Ready</td></tr>' +
      '<tr><td rowspan="2"><button type="button">Pay</button></td><td>Paid</td><td>Ready</td></tr>' +
      '<tr><td>Paid</td><td>Ready</td></tr></tbody></table>',
  },
  {
    name: 'a table inside a cell',
    body:
      '<table><tbody><tr><td><table><tbody><tr><td><button type="button">Pay</button></td><td>Paid</td></tr></tbody>' +
      '</table></td><td>Ready</td></tr></tbody></table>',
  },
  {
    name: 'content that overlaps inside its own cell',
    body: beside(
      '<button type="button">Go</button><span class="badge" style="margin-left: -4px; padding: 2px">New</span>',
      'Ready',
    ),
  },
  {
    name: 'an underlined link over the side of a badge',
    body: beside(
      '<a href="#order" style="text-decoration: none; border-bottom: 1px solid">Lindqvist W</a>',
      '<span class="badge" style="padding-left: 60px">Ready</span>',
    ),
  },
  {
    name: 'a badge over the side of a badge',
    body: beside('<span class="badge">Confirm</span>', '<span class="badge" style="padding-left: 40px">Ready</span>'),
  },
  {
    name: 'a bar drawn behind the next cell',
    body: beside('<div style="width: 160px; height: 24px; background: #dbeafe"></div>', 'Ready'),
  },
].map((apart: Omit<PlantedCase, 'rules'>): PlantedCase => ({ ...apart, rules: [] }))

/** The styles every case is drawn with. */
export const TABLE_STYLES: string = `
body { margin: 0; font: 16px/1.4 sans-serif; text-wrap: pretty; background: #ffffff; color: #111827; }
main { padding: 16px; }
p { margin: 0; }
.pill { display: inline-block; box-sizing: border-box; padding: 4px 12px; border-radius: 9999px; background: #e0e7ff; }
.row { display: block; }
table { border-collapse: collapse; }
.fixed { table-layout: fixed; width: 320px; }
.amount { font-size: 14px; }
.events { margin: 0; padding: 0; list-style: none; }
.events li { display: flex; gap: 8px; }
.clamped { display: -webkit-box; -webkit-box-orient: vertical; -webkit-line-clamp: 1; overflow: hidden; line-height: 1; }
.ellipsis { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; line-height: 1; }
td, th, [role="gridcell"] { padding: 4px; border: 1px solid #d1d5db; text-align: start; }
td.amount { text-align: end; }
.initial::first-letter { font-size: 28px; }
.drop::first-letter { float: left; font-size: 48px; line-height: 1; }
.hidden-text { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); }
button { padding: 4px; border: 1px solid #111827; background: #e5e7eb; font: inherit; }
.wide-button { width: 120px; text-align: start; }
.ghost { border: 0; background: transparent; }
.filling { box-sizing: border-box; width: 100%; }
.badge { display: inline-block; padding: 2px 24px 2px 2px; background: #dbeafe; }
.icon-link { display: inline-block; margin-left: 66px; padding: 4px; border: 1px solid #111827; }
.menu { position: absolute; left: 0; width: 200px; background: #ffffff; border: 1px solid #111827; }
.menu[hidden] { display: none; }
.pinned { position: sticky; left: 0; background: #ffffff; }
.board td { position: relative; padding: 0; border: 0; }
.low-row { height: 24px; }
.booking { height: 24px; line-height: 24px; background: #dbeafe; }
.vertical { display: block; height: 40px; writing-mode: vertical-rl; overflow-wrap: anywhere; }
`

// Amounts that end at one edge, each digit therefore starting on a fraction of a pixel of its own.
const amounts = (one: string): string => {
  const digit: string = `<span style="${one}">1</span>`
  const rows: readonly string[] = ['1561.05', '1468.80', '117.31', '91.16'].map(
    (amount: string): string => `<tr><td>Paid</td><td class="amount">${amount.split('1').join(digit)}</td></tr>`,
  )
  return `<table><tbody>${rows.join('')}</tbody></table>`
}

const DIGITS: readonly PlantedCase[] = [
  { name: 'digits of one width', body: amounts(''), rules: [] },
  { name: 'ones drawn narrower', body: amounts('letter-spacing: -4px'), rules: ['digits-misaligned'] },
]

/** Every case, the defects before the look-alikes of each rule. */
export const TABLE_CASES: readonly PlantedCase[] = [
  ...BROKEN_WORDS,
  ...SQUEEZED_WORDS,
  ...LINE_BREAKS,
  ...TRUNCATIONS,
  ...PILLS,
  ...WHOLE_WORDS,
  ...OVER_NEIGHBOURS,
  ...APART,
  ...DIGITS,
]
