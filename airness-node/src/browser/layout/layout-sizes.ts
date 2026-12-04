// The slot an image's `sizes` gives it, evaluated as the browser evaluates it: the grammar of the attribute, which
// the page-side steps of `layout-sources.ts` hand the page's own answers to media conditions and lengths.
//
// Each function is handed to the page with the rest of the layout tools, by its source, so it reads nothing outside
// its own parameters: one that needs another reaches it through the tools it is handed.

/** What evaluating `sizes` asks of the page: whether a media condition matches, and how wide a length is. */
interface SizesEnvironment {
  /** Whether a media condition matches now; an invalid condition never does. */
  readonly matches: (condition: string) => boolean
  /** The width a CSS length resolves to, in CSS pixels, or undefined when it is not a valid length. */
  readonly widthOf: (length: string) => number | undefined
}

/**
 * The entries of a `sizes` value, split at each comma outside parentheses, so `min(100vw, 40rem)` stays one length.
 * @param sizes the attribute's value.
 * @returns the entries, trimmed, without empty ones.
 */
export const sizesEntriesOf = (sizes: string): readonly string[] => {
  interface Split {
    readonly depth: number
    readonly entries: readonly string[]
    readonly current: string
  }
  const split: Split = (sizes.match(/[^(),]+|[(),]/gu) ?? []).reduce(
    (state: Split, piece: string): Split =>
      piece === ',' && state.depth === 0
        ? { depth: 0, entries: [...state.entries, state.current], current: '' }
        : {
            depth: state.depth + (({ '(': 1, ')': -1 } as Readonly<Record<string, number>>)[piece] ?? 0),
            entries: state.entries,
            current: state.current + piece,
          },
    { depth: 0, entries: [], current: '' },
  )
  return [...split.entries, split.current]
    .map((entry: string): string => entry.trim())
    .filter((entry: string): boolean => entry.length > 0)
}

/**
 * The media condition of one `sizes` entry and its length, the entry's last component value: a function such as
 * `calc()` whole, or the last word.
 * @param entry the entry.
 * @returns the condition, empty when there is none, and the length; undefined when the entry ends in a parenthesis
 * no function name opens, which closes a media condition and leaves the entry no length.
 */
export const sizesPartsOf = (entry: string): readonly [string, string] | undefined => {
  const text: string = entry.replaceAll(/\s+/gu, ' ').trim()
  if (!text.endsWith(')')) {
    const start: number = text.lastIndexOf(' ') + 1
    return [text.slice(0, start).trim(), text.slice(start)]
  }
  // Where the parenthesis closing the text opens, found by walking back from its end.
  const openingOf = (index: number, depth: number): number => {
    if (index < 0) {
      return -1
    }
    const level: number = depth - (({ '(': 1, ')': -1 } as Readonly<Record<string, number>>)[text.charAt(index)] ?? 0)
    return level === 0 ? index : openingOf(index - 1, level)
  }
  // Where the function name before an opening parenthesis starts.
  const nameStartOf = (index: number): number =>
    index > 0 && /[\w-]/u.test(text.charAt(index - 1)) ? nameStartOf(index - 1) : index
  const opening: number = openingOf(text.length - 1, 0)
  const start: number = opening < 0 ? opening : nameStartOf(opening)
  return start === opening ? undefined : [text.slice(0, start).trim(), text.slice(start)]
}

/** The steps `sizesSlotOf` reaches through the tools it is handed. */
export interface SizesGrammar {
  readonly sizesEntriesOf: typeof sizesEntriesOf
  readonly sizesPartsOf: typeof sizesPartsOf
}

/**
 * The slot width a `sizes` value gives an image: the length of its first entry whose media condition matches, or
 * `100vw` when none does. An entry whose length is not a valid one, or whose condition is invalid, is skipped, as
 * the browser skips it.
 * @param sizes the attribute's value.
 * @param environment how the page answers media conditions and lengths.
 * @param grammar the steps that split the value.
 * @returns the slot in CSS pixels, or undefined for a leading `auto`, which sizes a lazy image to its own box.
 */
export const sizesSlotOf = (
  sizes: string,
  environment: SizesEnvironment,
  grammar: SizesGrammar,
): number | undefined => {
  const entries: readonly string[] = grammar.sizesEntriesOf(sizes)
  if (entries[0]?.toLowerCase() === 'auto') {
    return undefined
  }
  const matched: number | undefined = entries
    .map((entry: string): number | undefined => {
      const [condition, length]: readonly [string, string] = grammar.sizesPartsOf(entry) ?? ['', '']
      const width: number | undefined = length === '' ? undefined : environment.widthOf(length)
      return width !== undefined && (condition === '' || environment.matches(condition)) ? width : undefined
    })
    .find((width: number | undefined): boolean => width !== undefined)
  return matched ?? environment.widthOf('100vw')
}
