// The axe probe of one element of a page, which the interaction pass runs on each control it hovers and focuses.
//
// A scan through `@axe-core/playwright` injects axe into the page each time, runs it there, then opens a blank page,
// injects axe into that one as well and merges the results of every frame in it: about a dozen browser calls. The
// interaction pass probes every control in hover and again in focus, so those scans took most of its time. A probe
// gives the document axe once, at its first probe, and each probe after it is one call: the same release of axe,
// run with the same options on the same element. An element of the page's own document has no frame below it, so
// there is nothing to merge.
import type { Page } from '@playwright/test'
import axe from 'axe-core'
import { type AccessibilityLevels, accessibilityLevels } from '#src/accessibility-levels'
import { projectSettings } from '#src/project-settings'
import { axeRunOptions } from './axe-rules.js'
import { axeRulesExcludedAt } from './browser-discovery.js'
import type { BrowserFinding, FindingPlace } from './browser-findings.js'
import { AXE_BUSY_RETRIES, type AxeResults, analyzed, findingsOf } from './scanner.js'

// The levels the project holds the two costly rules to, as every scan of the sweep measures at.
const LEVELS: AccessibilityLevels = accessibilityLevels(projectSettings)

/** The axe a probe runs, as the page holds it. */
interface AxeInPage {
  readonly version: string
  readonly run: (context: unknown, options: unknown) => Promise<AxeResults>
}

declare const window: Readonly<Record<string, AxeInPage | undefined>>

// Where the page keeps the copy of axe the probes gave it. A copy of its own, rather than the `axe` the page may load
// itself, such as a Storybook accessibility addon configured for its own checks, which would judge by its settings.
const PROBE_AXE: string = 'airnessProbeAxe'

/** The element, the options of the run, the release of axe it runs, and where the page keeps that axe. */
type ProbeArguments = readonly [string, Readonly<Record<string, unknown>>, string, string]

// Probe the element with the page's copy of axe, or answer nothing when the document does not hold this release
// of axe yet. Only what the findings are read from comes back.
const probeInPage = async ([selector, options, version, kept]: ProbeArguments): Promise<AxeResults | undefined> => {
  const held: AxeInPage | undefined = window[kept]
  if (held?.version !== version) {
    return undefined
  }
  const results: AxeResults = await held.run({ include: [[selector]] }, options)
  return { violations: results.violations, incomplete: results.incomplete }
}

// Axe defines itself as the page's `axe`, as `@axe-core/playwright` injects it, and is kept under a name of its own.
const INJECTION: string = `${axe.source}\n;window[${JSON.stringify(PROBE_AXE)}] = window.axe;`

const probed = async (page: Page, probe: ProbeArguments): Promise<AxeResults> => {
  const results: AxeResults | undefined = await page.evaluate(probeInPage, probe)
  if (results !== undefined) {
    return results
  }
  await page.evaluate(INJECTION)
  const injected: AxeResults | undefined = await page.evaluate(probeInPage, probe)
  if (injected === undefined) {
    throw new Error(`the page did not keep axe ${axe.version} once it was injected`)
  }
  return injected
}

/**
 * The axe scan of one element of the page's own document for some rules, as findings: what `axeFindings`
 * narrowed to that element and those rules finds, at a browser call a probe once the document holds axe.
 * @param page the settled page.
 * @param place where it is.
 * @param selector the element, which must be in the page's own document.
 * @param rules the rules it is probed with.
 * @returns the findings.
 */
export const axeElementFindings = async (
  page: Page,
  place: FindingPlace,
  selector: string,
  rules: readonly string[],
): Promise<readonly BrowserFinding[]> => {
  const options: Readonly<Record<string, unknown>> = {
    ...axeRunOptions(axeRulesExcludedAt(place.location), LEVELS),
    runOnly: { type: 'rule', values: rules },
    iframes: false,
  }
  const probe: ProbeArguments = [selector, options, axe.version, PROBE_AXE]
  return await findingsOf(
    page,
    place,
    await analyzed(page, async (): Promise<AxeResults> => await probed(page, probe), AXE_BUSY_RETRIES),
    { mayScroll: false },
  )
}
