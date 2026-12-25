// The one shape every browser rule reports in, and the one line it is printed as.
//
// The sweep runs many passes over many pages, states, viewports and engines, and an agent reading a
// failure has to know which of them produced it before it can reproduce it. Every rule therefore
// reports the same fields, and the line printed for it names each of them in the same order.

/** A viewport, in CSS pixels: one a page is loaded or a finding was measured at. */
export interface Viewport {
  readonly width: number
  readonly height: number
}

/** One defect a browser rule found. */
export interface BrowserFinding {
  /** The rule's name, as an exemption names it. */
  readonly rule: string
  /** The route path, or `story:<id>` for a Storybook story. */
  readonly location: string
  /** What the page was doing: `resting`, `hover`, `focus`, `dark`, `text-spacing`, and so on. */
  readonly state: string
  /** The browser engine: `chromium`, `firefox` or `webkit`. */
  readonly engine: string
  /** The viewport, or undefined for a finding that holds at every viewport. */
  readonly viewport: Viewport | undefined
  /** What is wrong, with the element it is wrong on and the values measured. */
  readonly message: string
  /** The elements to outline in the failure screenshot, as measured-node indices. */
  readonly elements: readonly number[]
  /** True when the sweep's signed-in visit made the finding, so it is reproduced signed in. */
  readonly isSignedIn?: boolean
  /**
   * Each element the message names, with its accessible name and its box, which tell apart controls that share a label.
   * They are printed after the message and take no part in what makes two findings the same.
   */
  readonly subjects?: readonly string[]
}

/** Where a finding was measured, without its rule and message. */
export type FindingPlace = Pick<BrowserFinding, 'location' | 'state' | 'engine' | 'viewport'>

const viewportText = (viewport: Viewport | undefined): string =>
  viewport === undefined ? '' : ` @${String(viewport.width)}x${String(viewport.height)}`

// What makes a finding the same as another: everything it says but the name and the box of its elements, which a
// measurement may read differently each time.
const identityOf = (finding: BrowserFinding): string =>
  `[${finding.rule}] ${finding.location}${viewportText(finding.viewport)} ` +
  `(${finding.engine}, ${finding.state}${finding.isSignedIn === true ? ', signed in' : ''}): ${finding.message}`

/**
 * The text line a finding is reported as.
 * @param finding the finding.
 * @returns `[rule] location @WxH (engine, state): message`, with `, signed in` after the state for a finding
 * the signed-in visit made, and the name and box of each element the message names in brackets at the end.
 */
export const findingLine = (finding: BrowserFinding): string => {
  const subjects: readonly string[] = finding.subjects ?? []
  return subjects.length === 0 ? identityOf(finding) : `${identityOf(finding)} [${subjects.join('; ')}]`
}

/**
 * A finding at a place.
 * @param place where it was measured.
 * @param rule the rule's name.
 * @param message what is wrong.
 * @param elements the measured-node indices to outline.
 * @returns the finding.
 */
export const findingAt = (
  place: FindingPlace,
  rule: string,
  message: string,
  elements: readonly number[] = [],
): BrowserFinding => ({ ...place, rule, message, elements })

/**
 * The findings with their duplicate lines removed, in the order they were found.
 * @param findings every finding, possibly repeated across measurements.
 * @returns one finding per distinct line, whatever the name and the box of its elements.
 */
export const distinctFindings = (findings: readonly BrowserFinding[]): readonly BrowserFinding[] => {
  const lines: readonly string[] = findings.map((finding: BrowserFinding): string => identityOf(finding))
  return findings.filter(
    (finding: BrowserFinding, index: number): boolean => lines.indexOf(identityOf(finding)) === index,
  )
}

/**
 * The distinct places among a set of findings, which is where a failure screenshot is taken.
 * @param findings the findings.
 * @returns one entry per location, state, engine and viewport, with the elements to outline there.
 */
export const failingPlaces = (
  findings: readonly BrowserFinding[],
): readonly (FindingPlace & { readonly elements: readonly number[] })[] => {
  const keyOf = (finding: FindingPlace): string =>
    `${finding.location}|${finding.state}|${finding.engine}|${viewportText(finding.viewport)}`
  const firsts: readonly BrowserFinding[] = findings.filter(
    (finding: BrowserFinding, index: number): boolean =>
      findings.findIndex((other: BrowserFinding): boolean => keyOf(other) === keyOf(finding)) === index,
  )
  return firsts.map((first: BrowserFinding): FindingPlace & { readonly elements: readonly number[] } => ({
    location: first.location,
    state: first.state,
    engine: first.engine,
    viewport: first.viewport,
    elements: [
      ...new Set<number>(
        findings
          .filter((finding: BrowserFinding): boolean => keyOf(finding) === keyOf(first))
          .flatMap((finding: BrowserFinding): readonly number[] => finding.elements),
      ),
    ],
  }))
}
