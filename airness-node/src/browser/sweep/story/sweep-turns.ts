// Which parts of the sweep are running, and how one of them comes to run alone.
//
// Each part is a process of its own, and the parts of every pass, engine and visitor run side by side. A story that
// did not finish rendering is loaded again with none of them beside it, so the part that loads it asks the others to
// hold: each finishes the item it is on and takes no other until the one that asked is done.
//
// The processes agree through empty files named by process. A part marks itself before it visits an item and then
// looks for one that asked to be alone, and a part that wants to be alone asks first and then looks for one that
// visits. Whichever comes second therefore sees the other, and gives way. Among several that ask, the one with the
// lowest process number goes first. A mark left by a process that has ended counts for nothing.
import { existsSync, mkdirSync, readdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import path from 'node:path'
import { isRecord } from '#src/json-shapes'

/** What a part needs to take its turn among the others. */
export interface Turns {
  /** Where the parts leave their marks. */
  readonly directory: string
  /** This part's process. */
  readonly pid: number
  readonly isAlive: (pid: number) => boolean
  /** Waits a moment before the part looks again. */
  readonly pause: () => Promise<void>
}

/** A part, by the pass it belongs to, one name for each pass of each engine and visitor. */
export interface SweepPart {
  readonly pass: string
  /** When the first part of the pass started, in milliseconds of the real clock. */
  readonly passStartedAt: number
}

type Mark = 'part' | 'visiting' | 'alone'

const markFile = ({ directory, pid }: Turns, mark: Mark): string => path.join(directory, mark, String(pid))

const leaveMark = (turns: Turns, mark: Mark, content: string = ''): void => {
  mkdirSync(path.join(turns.directory, mark), { recursive: true })
  writeFileSync(markFile(turns, mark), content)
}

const removeMark = (turns: Turns, mark: Mark): void => {
  rmSync(markFile(turns, mark), { force: true })
}

const marked = ({ directory, isAlive }: Turns, mark: Mark): readonly number[] => {
  const marks: string = path.join(directory, mark)
  return (existsSync(marks) ? readdirSync(marks) : []).map(Number).filter((pid: number): boolean => isAlive(pid))
}

const isMarkedByAnother = (turns: Turns, mark: Mark): boolean =>
  marked(turns, mark).some((pid: number): boolean => pid !== turns.pid)

/**
 * Say which pass this process runs a part of, until it starts another.
 * @param turns the part.
 * @param part the pass it belongs to.
 */
export const startPart = (turns: Turns, part: SweepPart): void => {
  leaveMark(turns, 'part', JSON.stringify(part))
}

const isSweepPart = (value: unknown): value is SweepPart =>
  isRecord(value) && typeof value['pass'] === 'string' && typeof value['passStartedAt'] === 'number'

// Another part may be starting as its record is read, and is then not at work yet.
const partOf = (turns: Turns, pid: number): readonly SweepPart[] => {
  try {
    const part: unknown = JSON.parse(readFileSync(markFile({ ...turns, pid }, 'part'), 'utf8'))
    return isSweepPart(part) ? [part] : []
  } catch {
    return []
  }
}

/** The parts at work at one moment, as one of them sees it. */
export interface PartsAtWork {
  /** The part that looked. */
  readonly own: SweepPart | undefined
  /** Every part on an item, the one that looked included. */
  readonly all: readonly SweepPart[]
}

/**
 * The parts at work now. One that holds while another runs alone is not, since it loads nothing.
 * @param turns the part that looks.
 * @returns the parts.
 */
export const partsAtWork = (turns: Turns): PartsAtWork => ({
  own: partOf(turns, turns.pid)[0],
  all: [...new Set<number>([turns.pid, ...marked(turns, 'visiting')])].flatMap((pid: number): readonly SweepPart[] =>
    partOf(turns, pid),
  ),
})

const isVisitStarted = (turns: Turns): boolean => {
  if (isMarkedByAnother(turns, 'alone')) {
    return false
  }
  leaveMark(turns, 'visiting')
  if (isMarkedByAnother(turns, 'alone')) {
    removeMark(turns, 'visiting')
    return false
  }
  return true
}

/**
 * Start on an item beside the other parts, once none of them runs alone or waits to.
 * @param turns the part.
 */
export const startVisit = async (turns: Turns): Promise<void> => {
  while (!isVisitStarted(turns)) {
    await turns.pause()
  }
}

/**
 * Be done with the item.
 * @param turns the part.
 */
export const endVisit = (turns: Turns): void => {
  removeMark(turns, 'visiting')
}

const isFirstToAsk = (turns: Turns): boolean => Math.min(...marked(turns, 'alone')) === turns.pid

const isAloneStarted = (turns: Turns): boolean => {
  if (!isFirstToAsk(turns) || isMarkedByAnother(turns, 'visiting')) {
    return false
  }
  leaveMark(turns, 'visiting')
  if (!isFirstToAsk(turns) || isMarkedByAnother(turns, 'visiting')) {
    removeMark(turns, 'visiting')
    return false
  }
  return true
}

/**
 * Ask the other parts to hold, and wait until each has finished the item it is on.
 * @param turns the part.
 */
export const startAlone = async (turns: Turns): Promise<void> => {
  leaveMark(turns, 'alone')
  while (!isAloneStarted(turns)) {
    await turns.pause()
  }
}

/**
 * Let the other parts go on.
 * @param turns the part.
 */
export const endAlone = (turns: Turns): void => {
  removeMark(turns, 'visiting')
  removeMark(turns, 'alone')
}
