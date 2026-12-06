// Work the sweep starts on a stack of its own.
//
// Playwright Test keeps a record of every browser call a test makes until the test ends, and the record
// holds the stack the call was made from, up to 50 frames: about 2 KB a call, and about 0.2 KB more for
// each frame. A part of a sweep pass is one test, which makes hundreds of thousands of calls, and it moves
// from page to page, from control to control and from stop to stop by recursion, so each call carried a
// frame for every page, control and stop before it, and soon all 50. Work started from a queued microtask
// begins a stack of its own, so a call records the frames of its own page, control or stop alone.

// Async, so work that throws before it returns its promise fails as one that rejects does.
const begun = async <Result>(work: () => Promise<Result>): Promise<Result> => await work()

/**
 * Do some work on a stack of its own, so each browser call it makes records only the frames below this one.
 * @param work the work.
 * @returns what the work returns, or its failure.
 */
export const onFreshStack = async <Result>(work: () => Promise<Result>): Promise<Result> =>
  await new Promise<Result>((resolve: (result: Promise<Result>) => void): void => {
    queueMicrotask((): void => {
      resolve(begun(work))
    })
  })
