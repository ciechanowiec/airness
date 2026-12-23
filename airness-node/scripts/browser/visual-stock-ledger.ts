// The stock ledger of the visual contract: a table wider than a phone, whose first column sticks.

// The months a stock ledger counts, each a column too wide for all of them to fit a phone.
const STOCK_MONTHS: readonly string[] = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun']
const STOCK_ITEMS: readonly string[] = ['Steel bolts', 'Copper wire', 'Pine boards']
/** A note that stands beside the ledger. */
export const STOCK_NOTE: string =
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

/**
 * A ledger of counts by item and month, scrolled sideways under its first column.
 * @param nameClass the classes of the cells of the first column.
 * @returns its markup.
 */
export const stockLedger = (nameClass: string): string => {
  const months: string = STOCK_MONTHS.map((month: string): string => monthHeader(month)).join('')
  const rows: string = STOCK_ITEMS.map((item: string, row: number): string => stockRow(nameClass, item, row)).join('')
  return (
    '<div className="ledger-scroll" tabIndex={0} role="region" aria-label="Stock by month"><table>' +
    `<thead><tr><th scope="col" className="${nameClass}">Item</th>${months}</tr></thead>` +
    `<tbody>${rows}</tbody></table></div>`
  )
}
