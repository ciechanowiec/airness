// The table cells the two rules over a table's text and controls are proved on in every pinned engine: each case that
// holds a defect beside the look-alikes that must stay silent. The names are invented.

/** One table, and the rules it must be reported under; none for a look-alike that holds no defect. */
export interface TableCase {
  readonly name: string
  readonly body: string
  readonly rules: readonly string[]
}

const WORD_BROKEN: readonly string[] = ['word-broken']

// A table of fixed layout whose first column is as wide as asked and breaks words that do not fit.
const narrow = (width: string, cell: string, style: string = 'overflow-wrap: anywhere'): string =>
  `<table class="fixed"><colgroup><col style="width: ${width}"><col></colgroup>` +
  `<tbody><tr><td style="${style}">${cell}</td><td>Paid</td></tr></tbody></table>`

const BROKEN_WORDS: readonly TableCase[] = [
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

const WHOLE_WORDS: readonly TableCase[] = [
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
  { name: 'automatic hyphenation', body: narrow('52px', 'reservation', 'hyphens: auto; -webkit-hyphens: auto') },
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
    name: 'a second line clipped away',
    body: narrow('60px', '<div style="height: 18px; line-height: 18px; overflow: hidden">Reservation</div>'),
  },
  {
    name: 'a broken word outside a table',
    body: '<p style="width: 40px; overflow-wrap: anywhere">Reservation</p>',
  },
  { name: 'words a comment and a tag part', body: narrow('200px', 'Lind<!-- -->qvist, <i>Anna</i>') },
].map((whole: Omit<TableCase, 'rules'>): TableCase => ({ ...whole, rules: [] }))

/** The styles every case is drawn with. */
export const TABLE_STYLES: string = `
body { margin: 0; font: 16px/1.4 sans-serif; text-wrap: pretty; background: #ffffff; color: #111827; }
main { padding: 16px; }
p { margin: 0; }
table { border-collapse: collapse; }
.fixed { table-layout: fixed; width: 320px; }
td, th, [role="gridcell"] { padding: 4px; border: 1px solid #d1d5db; text-align: start; }
.initial::first-letter { font-size: 28px; }
.drop::first-letter { float: left; font-size: 48px; line-height: 1; }
.hidden-text { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); }
.vertical { display: block; height: 40px; writing-mode: vertical-rl; overflow-wrap: anywhere; }
`

/** Every case, the defects before the look-alikes of each rule. */
export const TABLE_CASES: readonly TableCase[] = [...BROKEN_WORDS, ...WHOLE_WORDS]
