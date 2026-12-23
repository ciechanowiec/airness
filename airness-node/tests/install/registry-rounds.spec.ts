/* eslint-disable functional/immutable-data -- the stand-in registry records each round it is asked and each wait */
import { describe, expect, it } from 'vitest'
import { askInRounds, type Persistence, persistenceOf } from '@/install/registry-rounds.js'

const BRIEF: readonly number[] = [2000, 6000]
const MINUTE: number = 60_000
const RATE_LIMIT_MINUTES: number = 5

interface Asked {
  readonly answers: ReadonlyMap<string, Persistence>
  readonly rounds: readonly (readonly string[])[]
  readonly waits: readonly number[]
}

// Each question is answered by its script, one entry a round it is asked in, the last entry again once it is spent.
const asked = async (scripts: Readonly<Record<string, readonly Persistence[]>>): Promise<Asked> => {
  const rounds: Map<number, readonly string[]> = new Map<number, readonly string[]>()
  const waits: Map<number, number> = new Map<number, number>()
  const answerOf = (question: string): Persistence => {
    const script: readonly Persistence[] = scripts[question] ?? []
    const times: number = [...rounds.values()].filter((round: readonly string[]): boolean =>
      round.includes(question),
    ).length
    return script[times - 1] ?? script.at(-1) ?? 'never'
  }
  const answers: ReadonlyMap<string, Persistence> = await askInRounds(Object.keys(scripts), {
    ask: async (questions: readonly string[]): Promise<readonly Persistence[]> => {
      rounds.set(rounds.size, questions)
      await Promise.resolve()
      return questions.map((question: string): Persistence => answerOf(question))
    },
    persistence: (answer: Persistence): Persistence => answer,
    pause: async (milliseconds: number): Promise<void> => {
      waits.set(waits.size, milliseconds)
      await Promise.resolve()
    },
  })
  return { answers, rounds: [...rounds.values()], waits: [...waits.values()] }
}

describe('asking a registry in rounds', () => {
  it('asks once and waits for nothing when every answer stands', async () => {
    const result: Asked = await asked({ one: ['never'], two: ['never'] })
    expect(result.rounds).toEqual([['one', 'two']])
    expect(result.waits).toEqual([])
  })

  it('asks again only for what failed, and keeps the answers it has', async () => {
    const result: Asked = await asked({ held: ['never'], failing: ['briefly', 'never'] })
    expect(result.rounds).toEqual([['held', 'failing'], ['failing']])
    expect([...result.answers]).toEqual([
      ['held', 'never'],
      ['failing', 'never'],
    ])
  })

  it('gives a failure that lasts three attempts and then lets it stand', async () => {
    const result: Asked = await asked({ down: ['briefly'] })
    expect(result.rounds).toHaveLength(BRIEF.length + 1)
    expect(result.waits).toEqual(BRIEF)
    expect(result.answers.get('down')).toBe('briefly')
  })

  it('waits no longer for many failing documents than for one', async () => {
    const many: Asked = await asked(
      Object.fromEntries(Array.from({ length: 100 }, (_: unknown, index: number) => [String(index), ['briefly']])),
    )
    expect(many.waits).toEqual(BRIEF)
  })

  it('waits a rate limit out a minute at a time, without the failures whose attempts are spent', async () => {
    const result: Asked = await asked({ limited: ['patiently'], down: ['briefly'] })
    expect(result.waits).toEqual([...BRIEF, ...Array.from({ length: RATE_LIMIT_MINUTES }, (): number => MINUTE)])
    expect(result.rounds.at(-1)).toEqual(['limited'])
    expect(result.answers.get('limited')).toBe('patiently')
  })
})

describe('the persistence an answer deserves', () => {
  it.each([
    [429, 'patiently'],
    [500, 'briefly'],
    [502, 'briefly'],
    [599, 'briefly'],
    [401, 'never'],
    [404, 'never'],
    [600, 'never'],
  ] as const)('answers %i with %s', (status: number, expected: Persistence) => {
    expect(persistenceOf(status)).toBe(expected)
  })
})
/* eslint-enable functional/immutable-data -- nothing after the stand-ins records anything */
