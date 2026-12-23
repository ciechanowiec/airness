// A link that leads nowhere (rule `dead-link`): to nothing, to a script, or to a section the page does not hold.
//
// `#`, an empty address and `javascript:` make a link of what is a button: it opens nothing in a new tab, says nothing
// on hover and jumps to the top of the page when its script fails. A link to the top says `#top`. A link to a section
// by an id nobody carries, as a renamed heading leaves behind, does nothing at all when it is followed. A route a
// script keeps after the hash (`#/orders`) is an address of its own and is not judged.
import type { CandidateFinding } from '#src/browser/scan/browser-exemptions'
import type { LinkFacts } from './layout-facts.js'
import type { LayoutNode, LayoutSnapshot } from './layout-snapshot.js'
import { isRendered } from './media-rules.js'

/** The rule a link that leads nowhere is reported under. */
export const DEAD_LINK_RULE: string = 'dead-link'

const SCRIPT_ADDRESS: RegExp = /^javascript:/iu

const defectOf = ({ address, isMissing }: LinkFacts): string | undefined => {
  if (isMissing) {
    return `leads to ${address}, which names nothing on the page; name the id of the section it means`
  }
  return address === '' || address === '#' || SCRIPT_ADDRESS.test(address)
    ? `leads nowhere (href="${address}"); make it a button, or give it an address, such as #top`
    : undefined
}

/**
 * Every rendered link that leads nowhere.
 * @param snapshot the measured page.
 * @returns one candidate per link.
 */
export const findDeadLinks = (snapshot: LayoutSnapshot): readonly CandidateFinding[] =>
  snapshot.design.links.flatMap((link: LinkFacts): readonly CandidateFinding[] => {
    const node: LayoutNode | undefined = snapshot.nodes[link.node]
    const defect: string | undefined = defectOf(link)
    return node === undefined || defect === undefined || !isRendered(snapshot, node)
      ? []
      : [{ rule: DEAD_LINK_RULE, subjects: [node], message: `the link ${defect}: ${node.label}` }]
  })
