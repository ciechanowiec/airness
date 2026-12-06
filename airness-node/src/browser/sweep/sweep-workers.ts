// The workers the browser sweep runs on, and so the parts each pass is split into. Under the e2e gate the
// run has measured the memory the host has free and the machine the browsers run in, and says how many; a
// suite run any other way asks this host for its processors and installed memory. Every process of a run
// reads the same answer, so the runner and its workers agree on the parts: free memory changes between the
// starts of the runner and of each worker, and a worker that counted other parts would run other tests.
import { availableParallelism, totalmem } from 'node:os'
import { declaredSweepWorkers, SWEEP_WORKERS_ENVIRONMENT_VARIABLE, sweepWorkersFor } from '#src/browser/browser-run'

/** The workers a browser run spreads the sweep over, which is also the number of parts of each pass. */
export const SWEEP_WORKERS: number =
  declaredSweepWorkers(process.env[SWEEP_WORKERS_ENVIRONMENT_VARIABLE]) ??
  sweepWorkersFor(availableParallelism(), totalmem())
