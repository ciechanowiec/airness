// Asks a registry again for the documents it failed to give, when the failure is one that passes. The waits lie
// between whole rounds rather than between the requests of one document, so a lockfile of hundreds of packages
// waits out a failing registry once, not once for every batch. When the rounds are spent, the failure stands and the
// caller reports it, so a registry that cannot be read never passes for one that answered.
import { setTimeout as sleep } from 'node:timers/promises'

/**
 * How long a failure is worth asking again after: `never` for an answer that stands, `briefly` for a server error or
 * a failed connection, and `patiently` for a rate limit, which a registry holds against a shared address for minutes.
 */
export type Persistence = 'never' | 'briefly' | 'patiently'

/** How a wait between two rounds is spent, replaced only by tests. */
export type Pause = (milliseconds: number) => Promise<unknown>

// The waits every passing failure gets, the same as the registry lookups of the Maven goals.
const FIRST_WAIT_MS: number = 2000
const SECOND_WAIT_MS: number = 6000
const BRIEF_WAITS_MS: readonly number[] = [FIRST_WAIT_MS, SECOND_WAIT_MS]
// Once those are spent only rate limits are asked again, a minute apart, until five minutes were waited in all.
const RATE_LIMIT_WAIT_MS: number = 60_000
const RATE_LIMIT_BUDGET_MS: number = 300_000

const TOO_MANY_REQUESTS: number = 429
const SERVER_ERROR_FLOOR: number = 500
const SERVER_ERROR_CEILING: number = 599

/**
 * How long an answer that is no success is worth asking again after.
 * @param status the HTTP status.
 * @returns the persistence it deserves.
 */
export const persistenceOf = (status: number): Persistence => {
  if (status === TOO_MANY_REQUESTS) {
    return 'patiently'
  }
  return status >= SERVER_ERROR_FLOOR && status <= SERVER_ERROR_CEILING ? 'briefly' : 'never'
}

/** What the rounds ask, how they judge an answer, and how they wait. */
export interface Rounds<Question, Answer> {
  /** Asks every question, answering each in the order given. */
  readonly ask: (questions: readonly Question[]) => Promise<readonly Answer[]>
  /** Whether an answer is a failure worth asking again after. */
  readonly persistence: (answer: Answer) => Persistence
  readonly pause?: Pause | undefined
}

/**
 * Ask every question, and those whose failure may pass again in later rounds.
 * @param questions the questions.
 * @param rounds how to ask, judge and wait.
 * @returns the last answer to each question.
 */
export const askInRounds = async <Question, Answer>(
  questions: readonly Question[],
  rounds: Rounds<Question, Answer>,
): Promise<ReadonlyMap<Question, Answer>> => {
  const pause: Pause = rounds.pause ?? sleep
  const answered = async (asked: readonly Question[]): Promise<ReadonlyMap<Question, Answer>> => {
    const answers: readonly Answer[] = await rounds.ask(asked)
    return new Map(
      answers.flatMap((answer: Answer, index: number): readonly (readonly [Question, Answer])[] =>
        asked.slice(index, index + 1).map((question: Question): readonly [Question, Answer] => [question, answer]),
      ),
    )
  }
  const further = async (
    known: ReadonlyMap<Question, Answer>,
    round: number,
    waitedMs: number,
  ): Promise<ReadonlyMap<Question, Answer>> => {
    const brief: number | undefined = BRIEF_WAITS_MS[round]
    const open: readonly Question[] = [...known]
      .filter(([, answer]: readonly [Question, Answer]): boolean => {
        const persistence: Persistence = rounds.persistence(answer)
        return persistence === 'patiently' || (persistence === 'briefly' && brief !== undefined)
      })
      .map(([question]: readonly [Question, Answer]): Question => question)
    if (open.length === 0 || waitedMs >= RATE_LIMIT_BUDGET_MS) {
      return known
    }
    const waitMs: number = brief ?? RATE_LIMIT_WAIT_MS
    await pause(waitMs)
    return await further(new Map([...known, ...(await answered(open))]), round + 1, waitedMs + waitMs)
  }
  return await further(await answered(questions), 0, 0)
}
