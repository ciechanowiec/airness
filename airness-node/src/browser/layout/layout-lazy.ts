// The main picture of a page, loaded last (rule `image-lazy`).
//
// `loading="lazy"` tells the browser to put a picture off until layout shows it is needed, which is right below the
// fold and wrong for the one a reader is waiting for: it starts only once the styles have loaded and the page is laid
// out. The picture judged is the one the browser itself names the largest thing the page painted, so a page whose
// largest paint is text is not judged. Among pictures about as large, as the first row of a grid holds, one loaded at
// once is enough, and a Storybook story, which shows a component and no page, is not judged.
import type { CandidateFinding } from '#src/browser/scan/browser-exemptions'
import type { LayoutNode, LayoutSnapshot } from './layout-snapshot.js'

/** The rule a lazily loaded main picture is reported under. */
export const LAZY_IMAGE_RULE: string = 'image-lazy'

/**
 * The largest thing a page painted, where that is a picture the page loads lazily.
 * @param snapshot the measured page.
 * @returns one candidate, or nothing.
 */
export const findLazyLargest = (snapshot: LayoutSnapshot): readonly CandidateFinding[] => {
  const node: LayoutNode | undefined = snapshot.nodes[snapshot.design.lazyLargest]
  return node === undefined
    ? []
    : [
        {
          rule: LAZY_IMAGE_RULE,
          subjects: [node],
          message:
            'the largest thing on the first screen is a picture loaded lazily, so it starts last; drop ' +
            `loading="lazy" and give it fetchpriority="high": ${node.label}`,
        },
      ]
}
