import { describe, expect, it } from 'vitest'
import { onFreshStack } from '@/browser/sweep/fresh-stack'

// Playwright records up to this many frames of the stack a browser call is made from. Node's default of 10 would
// cap a deep stack and a shallow one alike, and hide the difference these tests are about.
const PLAYWRIGHT_STACK_LIMIT: number = 50

// The frames of the stack a call is made from, as Playwright records them: under V8's own limit, raised.
/* eslint-disable functional/immutable-data, unicorn/no-nonstandard-builtin-properties -- V8's limit has no standard spelling, and Playwright raises it as this does */
const stackDepth = async (): Promise<number> => {
  await Promise.resolve()
  const limit: number = Error.stackTraceLimit
  Error.stackTraceLimit = PLAYWRIGHT_STACK_LIMIT
  const stack: string = new Error('here').stack ?? ''
  Error.stackTraceLimit = limit
  return stack.split('\n').length - 1
}
/* eslint-enable functional/immutable-data, unicorn/no-nonstandard-builtin-properties -- the stack is captured */

// A recursion like the sweep's: each level awaits the next, with or without a stack of its own.
const recursed = async (levels: number, isFresh: boolean): Promise<number> => {
  if (levels === 0) {
    return await stackDepth()
  }
  const next = async (): Promise<number> => await recursed(levels - 1, isFresh)
  return isFresh ? await onFreshStack(next) : await next()
}

// A recursion like the keyboard walk's: each level waits on something of its own, as a stop waits on its key
// press, measures, and only then hands the rest of the walk a stack of its own. A level that has waited is
// resumed by V8, which then adds the chain of callers awaiting it. Every depth it measured, first level first.
const worked = async (levels: number): Promise<readonly number[]> => {
  await Promise.resolve()
  const here: number = await stackDepth()
  if (levels === 0) {
    return [here]
  }
  return [here, ...(await onFreshStack(async (): Promise<readonly number[]> => await worked(levels - 1)))]
}

const answering = async (): Promise<string> => {
  await Promise.resolve()
  return 'judged'
}

const rejecting = async (): Promise<never> => {
  await Promise.resolve()
  throw new Error('rejected')
}

const throwing = (): Promise<never> => {
  throw new Error('thrown')
}

describe('work on a stack of its own', () => {
  it('records as few frames at the fortieth level of a recursion as at the first', async () => {
    expect(await recursed(40, true)).toBe(await recursed(1, true))
  })

  it('records as few frames at the fortieth level as at the second when each level works before it recurses', async () => {
    const depths: readonly number[] = await worked(40)
    expect(depths.at(-1)).toBe(depths[1])
  })

  it('records fewer frames there than the same recursion awaited in place', async () => {
    expect(await recursed(40, true)).toBeLessThan(await recursed(40, false))
  })

  it('answers what the work returns', async () => {
    await expect(onFreshStack(answering)).resolves.toBe('judged')
  })

  it('answers the failure of work that rejects or throws before it returns its promise', async () => {
    await expect(onFreshStack(rejecting)).rejects.toThrow('rejected')
    await expect(onFreshStack(throwing)).rejects.toThrow('thrown')
  })
})
