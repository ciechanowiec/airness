// How the dialog reflow pass divides a place into chunks its parts share, stated over places of known controls.
import { describe, expect, it } from 'vitest'
import type { Viewport } from '@/browser/scan/browser-findings'
import {
  chunkUnits,
  type DialogChunk,
  dialogChunksOf,
  isChromeChunk,
  isChunkDisclosure,
} from '@/browser/sweep/interaction/dialog-reflow-policy'
import type { PlaceItem } from '@/browser/sweep/sweep-shared'

const PHONE: Viewport = { width: 390, height: 844 }
const DESKTOP: Viewport = { width: 1280, height: 800 }

const placeOf = (location: string, controls: number, viewport: Viewport = DESKTOP): PlaceItem => ({
  location: { location, url: `http://127.0.0.1/${location}`, isStory: false, edges: [], hasDarkMedia: false, controls },
  viewport,
})

const chunksOf = (place: PlaceItem): readonly number[] =>
  dialogChunksOf(place).map((chunk: DialogChunk): number => chunk.chunk)

describe('the chunks a place of the dialog reflow pass is judged in', () => {
  it('keeps a place of twenty controls or fewer whole', () => {
    expect([chunksOf(placeOf('/a', 0)), chunksOf(placeOf('/b', 10)), chunksOf(placeOf('/c', 20))]).toEqual([
      [0],
      [0],
      [0],
    ])
  })

  it('divides a place with more controls into a chunk for every twenty', () => {
    expect([chunksOf(placeOf('/a', 21)), chunksOf(placeOf('/b', 98))]).toEqual([
      [0, 1],
      [0, 1, 2, 3, 4],
    ])
  })

  it('deals the disclosures out in turn, so each belongs to exactly one chunk', () => {
    const chunks: readonly DialogChunk[] = dialogChunksOf(placeOf('/a', 60))
    expect(
      [0, 1, 2, 3, 4, 5, 6].map((index: number): readonly number[] =>
        chunks.filter((chunk: DialogChunk): boolean => isChunkDisclosure(chunk, index)).map((chunk) => chunk.chunk),
      ),
    ).toEqual([[0], [1], [2], [0], [1], [2], [0]])
  })

  it('gives each chunk its share of the place, rounded up, and every chunk some work', () => {
    expect([
      dialogChunksOf(placeOf('/a', 98)).map((chunk: DialogChunk): number => chunkUnits(chunk)),
      dialogChunksOf(placeOf('/b', 0)).map((chunk: DialogChunk): number => chunkUnits(chunk)),
    ]).toEqual([[20, 20, 20, 20, 20], [1]])
  })

  it('lets every chunk of the first place at a viewport judge the site chrome, and no other', () => {
    const items: readonly DialogChunk[] = [
      ...dialogChunksOf(placeOf('/first', 30, PHONE)),
      ...dialogChunksOf(placeOf('/first', 30, DESKTOP)),
      ...dialogChunksOf(placeOf('/second', 30, PHONE)),
      ...dialogChunksOf(placeOf('/second', 30, DESKTOP)),
    ]
    expect(items.map((item: DialogChunk): boolean => isChromeChunk(items, item))).toEqual([
      true,
      true,
      true,
      true,
      false,
      false,
      false,
      false,
    ])
  })
})
