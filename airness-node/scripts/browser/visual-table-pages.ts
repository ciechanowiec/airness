// The pages of the visual contract that hold a table: a ledger whose pinned column the counts pass beneath, and the
// orders whose first column is too narrow for the names or the button it holds.

/** A fixture page's body with its defect, and the same markup repaired. */
interface TableVariant {
  readonly defect: string
  readonly valid: string
}

// The months a stock ledger counts, each a column too wide for all of them to fit a phone.
const STOCK_MONTHS: readonly string[] = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun']
const STOCK_ITEMS: readonly string[] = ['Steel bolts', 'Copper wire', 'Pine boards']
const STOCK_NOTE: string =
  'Every shelf is counted on Monday morning, and a count that differs from the ledger by more than a tenth is ' +
  'checked again by a second person before the order for the next week is placed.'

// The counts of one item: a hundred times its row, plus its month.
const STOCK_BASE: number = 100

const monthHeader = (month: string): string => `<th scope="col">${month}</th>`

const countCell = (count: number): string => `<td>${String(count)}</td>`

const stockRow = (nameClass: string, item: string, row: number): string => {
  const counts: string = STOCK_MONTHS.map((_month: string, column: number): string =>
    countCell(STOCK_BASE * (row + 1) + column),
  ).join('')
  return `<tr><th scope="row" className="${nameClass}">${item}</th>${counts}</tr>`
}

const stockLedger = (nameClass: string): string => {
  const months: string = STOCK_MONTHS.map((month: string): string => monthHeader(month)).join('')
  const rows: string = STOCK_ITEMS.map((item: string, row: number): string => stockRow(nameClass, item, row)).join('')
  return (
    '<div className="ledger-scroll" tabIndex={0} role="region" aria-label="Stock by month"><table>' +
    `<thead><tr><th scope="col" className="${nameClass}">Item</th>${months}</tr></thead>` +
    `<tbody>${rows}</tbody></table></div>`
  )
}

const ORDERS: readonly (readonly [string, string])[] = [
  ['Lindqvist', 'Confirmed'],
  ['Wierzbicki', 'Delivered'],
]

const orderRow = ([customer, state]: readonly [string, string]): string =>
  `<tr><td>${customer}</td><td>${state}</td></tr>`

// One order to cancel, its button in a column of the class given, beside the state of the order.
const cancelling = (tableClass: string): string =>
  `<table className="${tableClass}"><thead><tr><th scope="col">Action</th><th scope="col">State</th></tr></thead>` +
  '<tbody><tr><td><button type="button" className="cancel">Cancel</button></td><td>Confirmed</td></tr></tbody></table>'

// The orders by customer, in a table whose layout the class sets.
const orders = (tableClass: string): string =>
  `<table className="${tableClass}"><thead><tr><th scope="col">Customer</th><th scope="col">State</th></tr></thead>` +
  `<tbody>${ORDERS.map((order: readonly [string, string]): string => orderRow(order)).join('')}</tbody></table>`

/** Each page's body in both modes, by its route. */
export const TABLE_PAGES: Readonly<Record<string, TableVariant>> = {
  // A stock ledger wider than a phone, scrolled sideways under its first column, which sticks. The defect sets the
  // column on a pale tint of partial alpha, which the counts show through; the repair makes it opaque, beside a
  // transparent sticky note that nothing passes beneath.
  'sticky-see-through': {
    defect: stockLedger('stock-name stock-name-veiled'),
    valid:
      stockLedger('stock-name') +
      '<div className="noted"><p className="side-note">Counted weekly</p><p className="noted-body">' +
      `${STOCK_NOTE}</p></div>`,
  },
  // A fixed layout gives the customer a column two letters wide, and `overflow-wrap` breaks each name to fit it. The
  // repair lets the columns take the width of their words.
  'word-broken': { defect: orders('orders orders-squeezed'), valid: orders('orders') },
  // A fixed layout gives the button a column narrower than it is, and the button runs over the state beside it. The
  // repair lets the column take the width of the button.
  'cell-overflow': { defect: cancelling('orders orders-cramped'), valid: cancelling('orders') },
}

/** The styles of these pages. */
export const TABLE_PAGE_STYLES: string = `
.ledger-scroll { overflow-x: auto; }
.ledger-scroll:focus-visible { outline: 2px solid #1d4ed8; outline-offset: 2px; }
.ledger-scroll table { border-collapse: collapse; }
.ledger-scroll th, .ledger-scroll td { min-width: 7rem; padding: 8px; text-align: start; white-space: nowrap; }
.stock-name { position: sticky; left: 0; background: #ffffff; }
.stock-name-veiled { background: rgb(240 244 255 / 45%); }
.noted { display: flex; gap: 16px; align-items: flex-start; min-height: 150svh; }
.side-note { position: sticky; top: 0; flex: 0 0 auto; max-width: 40%; margin: 0; }
.noted-body { min-width: 0; max-width: 16rem; margin: 0; }
.orders { width: 100%; border-collapse: collapse; }
.orders th, .orders td { padding: 4px; text-align: start; }
.orders-squeezed { table-layout: fixed; overflow-wrap: anywhere; }
.orders-squeezed th:first-child { width: 24px; }
.orders-cramped { table-layout: fixed; }
.orders-cramped th:first-child { width: 80px; }
.cancel { width: 120px; text-align: start; }
`
