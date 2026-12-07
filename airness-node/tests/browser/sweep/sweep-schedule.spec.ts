import { readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'

// The specification of the sweep, whose tests are the parts of each pass.
const SWEEP_SPEC: string = readFileSync(new URL('../../../src/browser/a11y.e2e.spec.ts', import.meta.url), 'utf8')

// Playwright keeps the tests of a describe block holding a hook it runs once per worker out of its fully parallel
// schedule, and cuts them into as many runs of consecutive tests as it has workers, so every part of a pass would
// wait behind the first.
const ONCE_PER_WORKER: RegExp = /\b(?:beforeAll|afterAll)\s*\(/u

describe('the schedule of the sweep', () => {
  it('runs the parts of a pass side by side, with no hook that runs once per worker', () => {
    expect(SWEEP_SPEC).not.toMatch(ONCE_PER_WORKER)
  })
})
