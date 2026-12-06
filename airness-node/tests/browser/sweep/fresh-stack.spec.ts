import { describe, expect, it } from 'vitest'
import { onFreshStack } from '@/browser/sweep/fresh-stack'

// The frames of the stack a call is made from, as an error made there records them.
const stackDepth = async (): Promise<number> => {
  await Promise.resolve()
  return (new Error('here').stack ?? '').split('\n').length - 1
}

// A recursion like the sweep's: each level awaits the next, with or without a stack of its own.
const recursed = async (levels: number, isFresh: boolean): Promise<number> => {
  if (levels === 0) {
    return await stackDepth()
  }
  const next = async (): Promise<number> => await recursed(levels - 1, isFresh)
  return isFresh ? await onFreshStack(next) : await next()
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
