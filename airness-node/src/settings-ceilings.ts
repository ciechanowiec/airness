// The ceilings of the node project settings a project may lower and never raise: a larger or malformed value leaves
// the harness's own.

const BYTES_PER_KIB: number = 1024
const BUNDLE_BUDGET_KIB: number = 1100

/** The gzipped client JavaScript ceiling, which a project may lower and never raise. */
export const BUNDLE_BUDGET_BYTES: number = BUNDLE_BUDGET_KIB * BYTES_PER_KIB

const DOCUMENT_BUDGET_KIB: number = 512

/** The uncompressed ceiling of each page's HTML document, which a project may lower and never raise. */
export const DOCUMENT_BUDGET_BYTES: number = DOCUMENT_BUDGET_KIB * BYTES_PER_KIB

/** How many routes the accessibility crawl may discover, which a project may lower and never raise. */
export const ACCESSIBILITY_ROUTE_BUDGET: number = 250

/**
 * How many viewports' worth of composited layers a page may keep near what it shows, which a project may lower
 * and never raise. A page whose promoted layers cover more holds that much in the graphics memory of every
 * visitor's device, and on a phone the browser may give up the page to free it.
 */
export const LAYER_AREA_BUDGET: number = 4
