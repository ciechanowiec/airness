// The fields of a built Payload configuration, each named by the path `/api/access` reports it under, for what the
// report leaves out.
import { asText, isArray, isRecord, readKey } from '@airness/node/json-shapes'

/** What joins the names on the way to a nested field. */
export const PATH_SEPARATOR: string = '.'

/** One field of the built configuration, by the path Payload reports it under. */
export interface ConfiguredField {
  readonly path: string
  /** Whether Payload reports the field but stores nothing behind it. */
  readonly isDataless: boolean
  /**
   * What the admin panel says about the field: its label and its description, in every language the configuration
   * writes them in, and those of each container without a name around it, whose fields it heads.
   */
  readonly captions: readonly string[]
}

/** The fields of each entity of the built configuration, keyed by the entity's slug. */
export type ConfiguredFields = Readonly<Record<string, readonly ConfiguredField[]>>

/** The field type Payload renders in the panel and keeps no column for. */
const UI_FIELD_TYPE: string = 'ui'

// A tab set is a container whose children live one level down; each tab hoists or adds a segment of its
// own, which is why it is walked apart from an ordinary named field.
const TABS_FIELD_TYPE: string = 'tabs'

// Blocks are reported as a map of their own, keyed by block slug, so a block adds its slug as a segment.
const BLOCKS_FIELD_TYPE: string = 'blocks'

/** A field's or tab's own name, or nothing when it is presentational and hoists its children. */
const nameOf = (subject: unknown): string | undefined => {
  const name: unknown = readKey(subject, 'name')
  return typeof name === 'string' && name.length > 0 ? name : undefined
}

// A named container adds its segment; an unnamed one - a row, a collapsible, an unnamed group or tab -
// stores nothing of its own, and Payload reports its children at the parent's level.
const prefixUnder = (prefix: string, name: string | undefined): string =>
  name === undefined ? prefix : `${prefix}${name}${PATH_SEPARATOR}`

// A text, or one for each language. Payload also takes a function, which answers only in the panel.
const textsOf = (written: unknown): readonly string[] =>
  (isRecord(written) ? Object.values(written) : [written]).filter(
    (text: unknown): text is string => typeof text === 'string',
  )

// A tab writes its description beside its label, and every other field within its `admin` block. An array names its rows
// apart, one and several.
const captionsOf = (subject: unknown): readonly string[] =>
  [
    readKey(subject, 'label'),
    readKey(subject, 'description'),
    readKey(readKey(subject, 'admin'), 'description'),
    readKey(readKey(subject, 'labels'), 'singular'),
    readKey(readKey(subject, 'labels'), 'plural'),
  ].flatMap((written: unknown): readonly string[] => textsOf(written))

const captionsUnder = (subject: unknown, captions: readonly string[]): readonly string[] =>
  nameOf(subject) === undefined ? [...captions, ...captionsOf(subject)] : []

/** Where in the configuration a list of fields stands. */
interface Place {
  /** The prefix the paths of its fields are composed under. */
  readonly prefix: string
  /** The blocks around it, because a block may contain itself. */
  readonly enclosingBlocks: readonly unknown[]
  /** The blocks the configuration declares once, which a blocks field may name by slug. */
  readonly sharedBlocks: readonly unknown[]
  /** What the containers without a name around the list say, since no path names them. */
  readonly captions: readonly string[]
}

/** A list of child fields, and where it stands. */
interface ChildFields extends Place {
  readonly fields: unknown
}

// A block that contains itself is walked once, as Payload denies the repeated occurrence and reports no field of it.
const blockFieldsOf = (field: unknown, place: Place): readonly ChildFields[] => {
  const references: unknown = readKey(field, 'blockReferences')
  const listed: unknown = isArray(references) ? references : readKey(field, 'blocks')
  return (isArray(listed) ? listed : [])
    .map((block: unknown): unknown =>
      typeof block === 'string'
        ? place.sharedBlocks.find((sharedBlock: unknown): boolean => readKey(sharedBlock, 'slug') === block)
        : block,
    )
    .filter((block: unknown): boolean => !place.enclosingBlocks.includes(block))
    .map(
      (block: unknown): ChildFields => ({
        ...place,
        fields: readKey(block, 'fields'),
        prefix: `${prefixUnder(place.prefix, nameOf(field))}${asText(readKey(block, 'slug'))}${PATH_SEPARATOR}`,
        enclosingBlocks: [...place.enclosingBlocks, block],
        captions: [],
      }),
    )
}

// Stated as the lists to descend into rather than by recursing here, so the walk below recurses into
// itself alone. A tab set contributes one list per tab, each hoisting or adding its own segment; a blocks
// field contributes one per block; a UI field contributes none; everything else contributes its own
// `fields`, which is absent on a leaf and read as an empty list.
const childFieldsOf = (field: unknown, place: Place): readonly ChildFields[] => {
  const type: unknown = readKey(field, 'type')
  if (type === UI_FIELD_TYPE) {
    return []
  }
  if (type === BLOCKS_FIELD_TYPE) {
    return blockFieldsOf(field, place)
  }
  if (type === TABS_FIELD_TYPE) {
    const tabs: unknown = readKey(field, 'tabs')
    return (isArray(tabs) ? tabs : []).map(
      (tab: unknown): ChildFields => ({
        ...place,
        fields: readKey(tab, 'fields'),
        prefix: prefixUnder(place.prefix, nameOf(tab)),
        captions: captionsUnder(tab, place.captions),
      }),
    )
  }
  return [
    {
      ...place,
      fields: readKey(field, 'fields'),
      prefix: prefixUnder(place.prefix, nameOf(field)),
      captions: captionsUnder(field, place.captions),
    },
  ]
}

// A tab set has no name of its own, and each of its named tabs is reported as a field. Any other field without a
// name, presentational or a UI control, is reported by nothing, so it names no path.
const namedIn = (field: unknown, { prefix, captions }: Place): readonly ConfiguredField[] => {
  const type: unknown = readKey(field, 'type')
  const tabs: unknown = readKey(field, 'tabs')
  return (type === TABS_FIELD_TYPE && isArray(tabs) ? tabs : [field]).flatMap(
    (subject: unknown): readonly ConfiguredField[] => {
      const name: string | undefined = nameOf(subject)
      return name === undefined
        ? []
        : [
            {
              path: `${prefix}${name}`,
              isDataless: type === UI_FIELD_TYPE,
              captions: [...captions, ...captionsOf(subject)],
            },
          ]
    },
  )
}

const configuredInFields = (fields: unknown, place: Place): readonly ConfiguredField[] =>
  (isArray(fields) ? fields : []).flatMap((field: unknown): readonly ConfiguredField[] => [
    ...namedIn(field, place),
    ...childFieldsOf(field, place).flatMap((child: ChildFields): readonly ConfiguredField[] =>
      configuredInFields(child.fields, child),
    ),
  ])

/**
 * Every field path Payload reports for a built configuration, in and out of blocks. A report leaves two things
 * out that only the configuration says: which of its paths have no data behind them, and which paths lie beneath
 * a field it collapsed to a bare `true`.
 *
 * Read through the untyped accessors rather than through Payload's types, because this package depends
 * on nothing: what arrives is the configuration Payload booted, and what is read of it is the same keys
 * the response is built from.
 * @param config the built Payload configuration, as its module's default export.
 * @returns the fields of each entity, keyed by slug.
 */
export const configuredFieldsIn = (config: unknown): ConfiguredFields => {
  const [collections, globals, blocks]: readonly unknown[] = ['collections', 'globals', 'blocks'].map(
    (key: string): unknown => readKey(config, key),
  )
  const sharedBlocks: readonly unknown[] = isArray(blocks) ? blocks : []
  // A collection and a global may share a slug, and a report and an entry name both by it, so their fields join.
  const entities: readonly unknown[] = [collections, globals].flatMap((listed: unknown): readonly unknown[] =>
    isArray(listed) ? listed : [],
  )
  return entities.reduce<ConfiguredFields>((earlier: ConfiguredFields, entity: unknown): ConfiguredFields => {
    const slug: string = asText(readKey(entity, 'slug'))
    const place: Place = { prefix: '', enclosingBlocks: [], sharedBlocks, captions: [] }
    return { ...earlier, [slug]: [...(earlier[slug] ?? []), ...configuredInFields(readKey(entity, 'fields'), place)] }
  }, {})
}
