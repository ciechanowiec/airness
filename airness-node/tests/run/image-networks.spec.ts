import { describe, expect, it } from 'vitest'
import type { RunResult } from '@/exec.js'
import { joinNetworks } from '@/run/image-networks.js'
import type { ServicesDescription } from '@/run/services-description.js'

const RUN: ServicesDescription = {
  prefix: 'shop-ab12',
  network: 'shop-ab12',
  labels: ['--label=airness.owner.pid=7'],
  variables: [],
  published: [],
}

const answered = (stdout: string, code: number = 0): RunResult => ({ code, output: stdout, stdout })

interface Joined {
  readonly failure: string | undefined
  readonly lines: readonly string[]
}

// Joins the networks of the run on a docker that prints an answer for each command starting with its key.
const join = (answers: Readonly<Record<string, RunResult>>): Joined => {
  const lines: string[] = []
  const failure: string | undefined = joinNetworks((commandArguments: readonly string[]): RunResult => {
    const line: string = commandArguments.join(' ')
    // eslint-disable-next-line functional/immutable-data -- the stand-in records what docker was asked
    lines.push(line)
    return Object.entries(answers).find(([start]): boolean => line.startsWith(start))?.[1] ?? answered('')
  }, RUN)
  return { failure, lines }
}

describe('the networks of a boot', () => {
  it('are made for a run that starts no service', () => {
    const { failure, lines } = join({})
    expect(failure).toBeUndefined()
    expect(lines.filter((line: string): boolean => line.startsWith('network connect'))).toEqual([])
    // A later run finds the networks of a run that was killed by their owner.
    const created: readonly string[] = lines.filter((line: string): boolean => line.startsWith('network create'))
    expect(created).toHaveLength(2)
    expect(created.every((line: string): boolean => line.includes(' --label=airness.owner.pid=7 '))).toBe(true)
  })

  it('hold a service under its own name alone when it has no alias', () => {
    const { failure, lines } = join({
      'network inspect': answered('shop-ab12-db \n'),
      inspect: answered('{"shop-ab12":{"Aliases":null}}\n'),
    })
    expect(failure).toBeUndefined()
    expect(lines).toContain('network connect shop-ab12-inner shop-ab12-db')
  })

  it.each([
    ['network create', 'all predefined address pools have been fully subnetted'],
    ['network inspect', 'network shop-ab12 not found'],
    ['inspect', 'No such object: shop-ab12-db'],
    ['network connect', 'endpoint with name shop-ab12-db already exists'],
  ])('are refused with what docker says when %s fails', (command: string, reason: string) => {
    const { failure } = join({
      'network inspect': answered('shop-ab12-db'),
      inspect: answered('{}'),
      [command]: answered(`${reason}\n`, 1),
    })
    expect(failure).toBe(reason)
  })
})
