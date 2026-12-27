// The fields the rules over a field's label and over the option a select shows are proved on in the pinned engines:
// each case that holds a defect beside the look-alikes that must stay silent. The names are invented.

import type { PlantedCase } from '#browser/planted-cases'

const FIELD_LABEL: readonly string[] = ['field-label']
const SELECT_CLIPPED: readonly string[] = ['select-clipped']

// A label whose text stands inside the given box, before its field.
const around = (open: string, close: string): string =>
  `<form>${open}<label for="club"><span>Club</span></label>${close}<input id="club"></form>`

const HIDDEN_LABELS: readonly PlantedCase[] = [
  {
    name: 'a label in a visually hidden box',
    body: around('<div class="hidden-text">', '</div>'),
  },
  {
    name: 'a label two boxes inside a hidden one',
    body: around('<div class="hidden-text"><p>', '</p></div>'),
  },
  {
    name: 'a visually hidden label around a span',
    body: '<label for="a" class="hidden-text"><b>Club</b></label><input id="a">',
  },
  {
    name: 'a label in a box of no height',
    body: around('<div style="height: 0; overflow: hidden">', '</div>'),
  },
  {
    name: 'a label in a box clipped away',
    body: around('<div style="clip-path: inset(50%)">', '</div>'),
  },
  {
    name: 'a hidden box inside the label that holds the field',
    body: '<label><span class="hidden-text"><b>Club</b></span><input></label>',
  },
  {
    name: 'a positioned label inside a positioned hidden box',
    body: around(
      '<div style="position: relative; height: 0; overflow: hidden"><div style="position: absolute">',
      '</div></div>',
    ),
  },
].map(
  (hidden: Omit<PlantedCase, 'rules'>): PlantedCase => ({
    ...hidden,
    rules: FIELD_LABEL,
  }),
)

const SHOWN_LABELS: readonly PlantedCase[] = [
  { name: 'a label in a plain box', body: around('<div>', '</div>') },
  {
    name: 'a label in a box that cuts nothing',
    body: around('<div style="overflow: hidden">', '</div>'),
  },
  {
    name: 'a label running out of a box of no height',
    body: around('<div style="height: 0">', '</div>'),
  },
  {
    name: 'a label in a box without a box',
    body: around('<div style="display: contents; overflow: hidden">', '</div>'),
  },
  {
    name: 'a positioned label that escapes the box around it',
    body: around('<div style="height: 0; overflow: hidden"><div style="position: absolute">', '</div></div>'),
  },
  {
    name: 'a fixed label that escapes a positioned box',
    body: around(
      '<div style="position: relative; height: 0; overflow: hidden"><div style="position: fixed; top: 0">',
      '</div></div>',
    ),
  },
  {
    name: 'a closed panel that holds the label and its field',
    body: `<div style="height: 0; overflow: hidden">${around('<div>', '</div>')}</div>`,
  },
].map((shown: Omit<PlantedCase, 'rules'>): PlantedCase => ({ ...shown, rules: [] }))

/** The labels, judged in every pinned engine. */
export const LABEL_CASES: readonly PlantedCase[] = [...HIDDEN_LABELS, ...SHOWN_LABELS]

const OPTIONS: string =
  '<option>New</option><option selected>Awaiting payment</option><option>Paid in full by the club</option>'

const select = (style: string, options: string = OPTIONS, attributes: string = ''): string =>
  `<label for="state">State</label><select id="state" style="${style}" ${attributes}>${options}</select>`

const chosenByScript = (style: string): string =>
  select(style, '<option disabled>Choose a state here</option><option>New</option>') +
  "<script>document.querySelector('select').selectedIndex = 0</script>"

const CUT_OPTIONS: readonly PlantedCase[] = [
  { name: 'a select too narrow for its option', body: select('width: 100px') },
  {
    name: 'an ellipsis in place of the end',
    body: select('width: 100px; text-overflow: ellipsis'),
  },
  {
    name: 'a select without its own arrow',
    body: select('width: 120px; appearance: none; padding: 4px 32px 4px 8px'),
  },
  {
    name: 'a select no wider than its longest style allows',
    body: select('width: 100%; max-width: 100px'),
  },
  {
    name: 'a select shrunk by its neighbours',
    body: `<div style="display: flex; width: 90px">${select('flex: 1; min-width: 0')}</div>`,
  },
  {
    name: 'a select in a narrow column',
    body: `<table class="fixed"><tr><td style="width: 80px">${select('width: 100%')}</td><td>Paid</td></tr></table>`,
  },
  {
    name: 'text a coarse pointer makes larger',
    body: select('width: 150px', OPTIONS, 'class="raised"'),
  },
  {
    name: 'an option of a group, named by its label',
    body: select('width: 80px', '<optgroup label="Open"><option label="Awaiting payment">AP</option></optgroup>'),
  },
  {
    name: 'a disabled option a script chose',
    body: chosenByScript('width: 60px'),
  },
  {
    name: 'a customizable select of one line',
    body: select('width: 100px; appearance: base-select; white-space: nowrap'),
  },
  {
    name: 'a disabled option in a customizable select',
    body: chosenByScript('width: 60px; appearance: base-select; white-space: nowrap'),
  },
  { name: 'a select far down the page', body: `<div style="height: 3000px"></div>${select('width: 100px')}` },
  { name: 'a select under a dialog', body: `${select('width: 100px')}<div class="cover">Welcome</div>` },
  {
    name: 'a select whose width is animated',
    body: select('width: 100px; transition: width 2s'),
  },
].map(
  (cut: Omit<PlantedCase, 'rules'>): PlantedCase => ({
    ...cut,
    rules: SELECT_CLIPPED,
  }),
)

const WHOLE_OPTIONS: readonly PlantedCase[] = [
  { name: 'a select as wide as its longest option', body: select('') },
  {
    name: 'a select wide enough for the option it shows alone',
    body: select('width: 170px'),
  },
  {
    name: 'a select without its own arrow, with room',
    body: select('width: 200px; appearance: none; padding: 4px 32px 4px 8px'),
  },
  {
    name: 'a select as wide as the option it shows',
    body: select('field-sizing: content'),
  },
  {
    name: 'a wide select in a border box',
    body: select('width: 200px; box-sizing: border-box; padding: 8px'),
  },
  {
    name: 'a short option beside long ones',
    body: select('width: 80px', OPTIONS.replace(' selected', '')),
  },
  {
    name: 'an empty option',
    body: select('width: 30px', '<option></option><option>Awaiting payment</option>'),
  },
  { name: 'a select of no option', body: select('width: 30px', '') },
  {
    name: 'a list of several rows',
    body: select('width: 60px', OPTIONS, 'size="3"'),
  },
  {
    name: 'a select of several choices',
    body: select('width: 60px', OPTIONS, 'multiple'),
  },
  {
    name: 'a disabled select',
    body: select('width: 60px', OPTIONS, 'disabled'),
  },
  {
    name: 'a transparent select over the control that shows its choice',
    body: select('width: 60px; opacity: 0'),
  },
  {
    name: 'a select drawn without its text',
    body: select('width: 60px; color: transparent'),
  },
  {
    name: 'a select hidden from sight',
    body: select('width: 60px; visibility: hidden'),
  },
  {
    name: 'a select in a visually hidden box',
    body: `<div class="hidden-text">${select('width: 100%; padding: 8px 40px 8px 12px')}</div>`,
  },
  {
    name: 'a select in a collapsed panel',
    body: `<div style="width: 0; overflow: hidden">${select('width: 100%; padding: 8px 40px 8px 12px')}</div>`,
  },
  { name: 'a select clipped away', body: select('width: 40px; clip-path: inset(50%)') },
  { name: 'a faint select beneath the control that shows its choice', body: select('width: 60px; opacity: 0.01') },
  { name: 'a select whose text is moved out of it', body: select('width: 60px; text-indent: -999px') },
  { name: 'a select whose text is not painted', body: select('width: 60px; -webkit-text-fill-color: transparent') },
  { name: 'a customizable select that wraps', body: select('width: 120px; appearance: base-select') },
  {
    name: 'a customizable select drawn by its own button',
    body: select(
      'width: 40px; appearance: base-select; white-space: nowrap',
      `<button aria-label="Menu">=</button>${OPTIONS}`,
    ),
  },
  {
    name: 'an option the margins of the page leave no room for',
    body: select('width: 100%', '<option>Conference room on the second floor, west wing</option>'),
  },
  {
    name: 'an option the padding of a card leaves no room for',
    body: `<div style="padding: 24px">${select('width: 100%', '<option>Conference room on the second floor</option>')}</div>`,
  },
  {
    name: 'an option wider than the phone',
    body: select(
      'width: 100%',
      '<option>The club of the northern districts and of every town beside the long river to the sea</option>',
    ),
  },
].map((whole: Omit<PlantedCase, 'rules'>): PlantedCase => ({ ...whole, rules: [] }))

/** The selects, judged in Chromium, where the touch pass runs. */
export const SELECT_CASES: readonly PlantedCase[] = [...CUT_OPTIONS, ...WHOLE_OPTIONS]

/** The styles of every case. */
export const FIELD_STYLES: string = `
body { font: 16px sans-serif; margin: 16px; }
input, select { font: inherit; }
.hidden-text { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); }
.cover { position: fixed; inset: 0; background: #ffffff; }
.fixed { table-layout: fixed; width: 200px; }
.raised { font-size: 13px; }
@media (pointer: coarse) { .raised { font-size: 20px; } }
`
