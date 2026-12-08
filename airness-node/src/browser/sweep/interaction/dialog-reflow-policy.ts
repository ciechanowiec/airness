// How the dialog reflow pass divides a place's work into items the parts of the pass share. Each dialog is opened
// on the place loaded afresh, so the dialogs of one place need not be judged by one part: a page whose many
// controls open dialogs held one part for seventeen minutes while the others stood idle. A place is therefore
// divided into chunks of its disclosures, each an item of its own, and a place with few controls stays whole.
import type { PlaceItem } from '#src/browser/sweep/sweep-shared'
import { placeUnits } from './sweep-interaction-plan.js'

// The most controls one chunk of a place answers for. A chunk loads the place once more than a whole place
// would, which costs little beside the loads each of its dialogs takes.
const CONTROLS_PER_CHUNK: number = 20

/** One chunk of a place: the disclosures whose index leaves `chunk` when divided by `chunks`. */
export interface DialogChunk extends PlaceItem {
  readonly chunk: number
  readonly chunks: number
}

/**
 * The chunks a place is judged in.
 * @param item the place.
 * @returns one chunk for every twenty of its controls, and at least one.
 */
export const dialogChunksOf = (item: PlaceItem): readonly DialogChunk[] => {
  const chunks: number = Math.max(1, Math.ceil(item.location.controls / CONTROLS_PER_CHUNK))
  return Array.from({ length: chunks }, (_unused: unknown, chunk: number): DialogChunk => ({ ...item, chunk, chunks }))
}

/**
 * Whether a disclosure of the place belongs to the chunk. Its disclosures are dealt out in turn, so the dialogs
 * of a place, which often stand together, spread across its chunks.
 * @param item the chunk.
 * @param index the disclosure's index on the place.
 * @returns whether the chunk judges it.
 */
export const isChunkDisclosure = (item: DialogChunk, index: number): boolean => index % item.chunks === item.chunk

/**
 * The work a chunk carries, its share of the place's.
 * @param item the chunk.
 * @returns the units, at least one.
 */
export const chunkUnits = (item: DialogChunk): number => Math.max(1, Math.ceil(placeUnits(item) / item.chunks))

/**
 * Whether a chunk judges the disclosures in the site chrome, which renders alike on every page: every chunk of
 * the first place at its viewport does, so each chrome dialog is judged once whichever chunk holds it.
 * @param items every chunk of the pass, in order.
 * @param item the chunk.
 * @returns whether it judges the chrome.
 */
export const isChromeChunk = (items: readonly DialogChunk[], item: DialogChunk): boolean =>
  items.find((other: DialogChunk): boolean => other.viewport.width === item.viewport.width)?.location.location ===
  item.location.location
