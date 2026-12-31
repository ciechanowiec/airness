// The pages of the visual contract whose table gives its first column too little room for the names or the button it holds.

/** A fixture page's body with its defect, and the same markup repaired. */
interface TableVariant {
  readonly defect: string
  readonly valid: string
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
  // A fixed layout gives the customer a column two letters wide, and `overflow-wrap` breaks each name to fit it. The
  // repair lets the columns take the width of their words.
  'word-broken': { defect: orders('orders orders-squeezed'), valid: orders('orders') },
  // A fixed layout gives the button a column narrower than it is, and the button runs over the state beside it. The
  // repair lets the column take the width of the button.
  'cell-overflow': { defect: cancelling('orders orders-cramped'), valid: cancelling('orders') },
}

/** The styles of these pages. */
export const TABLE_PAGE_STYLES: string = `
.orders { width: 100%; border-collapse: collapse; }
.orders th, .orders td { padding: 4px; text-align: start; }
.orders-squeezed { table-layout: fixed; overflow-wrap: anywhere; }
.orders-squeezed th:first-child { width: 24px; }
.orders-cramped { table-layout: fixed; }
.orders-cramped th:first-child { width: 80px; }
.cancel { width: 120px; text-align: start; }
`
