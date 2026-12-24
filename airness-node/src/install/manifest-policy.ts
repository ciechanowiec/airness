// What a member's package.json states that another file decides: the Node it runs on, which the toolchain
// pins, and what every member of a workspace states alike. Nothing else compares them. pnpm refuses a range
// for itself that leaves the pinned pnpm out, but only warns about one for Node.
import { satisfies, validRange } from 'semver'
import { asText, readKey } from '#src/json-shapes'

/** What the rules read for one member. */
export interface ManifestInputs {
  /** The member's parsed package.json. */
  readonly manifest: unknown
  /** The parsed package.json of the workspace root, or undefined for the root itself. */
  readonly root: unknown
  /** The Node that runs the gate, which the toolchain pins. */
  readonly node: string
}

const UNSTATED: string = 'none'

const statedIn = (manifest: unknown, field: string): string => {
  const text: string = asText(readKey(manifest, field)).trim()
  return text === '' ? UNSTATED : text
}

const engineFindings = (manifest: unknown, node: string): readonly string[] => {
  const range: unknown = readKey(readKey(manifest, 'engines'), 'node')
  if (range === undefined) {
    return []
  }
  const written: string = asText(range)
  return written !== '' && validRange(written) !== null && satisfies(node, written)
    ? []
    : [
        `engines.node is ${written === '' ? 'no version range' : written}, which leaves out the pinned Node ${node}; ` +
          'write a range that holds it',
      ]
}

// A root that is never released states no version, and then each member states its own.
const agreementFindings = (manifest: unknown, root: unknown): readonly string[] =>
  ['version', 'type'].flatMap((field: string): readonly string[] => {
    const own: string = statedIn(manifest, field)
    const shared: string = statedIn(root, field)
    return own === shared || shared === UNSTATED
      ? []
      : [`${field} is ${own}, but the workspace root states ${shared}; state the same in both`]
  })

const statementFindings = (manifest: unknown): readonly string[] => [
  ...(asText(readKey(manifest, 'description')).trim() === ''
    ? ['description is missing; say in one sentence what this member is']
    : []),
  ...(typeof readKey(manifest, 'private') === 'boolean'
    ? []
    : ['private is not stated; write true, or false for a member that is published']),
]

/**
 * Every way a member's package.json departs from what the toolchain and its workspace decide.
 * @param inputs the manifests and the pinned Node.
 * @returns one finding per defect.
 */
export const manifestFindings = (inputs: ManifestInputs): readonly string[] => [
  ...engineFindings(inputs.manifest, inputs.node),
  ...(inputs.root === undefined
    ? []
    : [...agreementFindings(inputs.manifest, inputs.root), ...statementFindings(inputs.manifest)]),
]
