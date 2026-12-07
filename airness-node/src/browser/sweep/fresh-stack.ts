// Work the sweep starts on a stack of its own.
//
// Playwright Test keeps a record of every browser call a test makes until the test ends, and the record
// holds the stack the call was made from, up to 50 frames: about 2 KB a call, and about 0.2 KB more for
// each frame. Each frame's text is cut from the whole stack Playwright captured, which it keeps alive, so a
// call made under 50 frames holds about 13 KB more. A part of a sweep pass is one test, which makes
// hundreds of thousands of calls, and it moves from page to page, from control to control and from stop to
// stop by recursion, so each call carried a frame for every page, control and stop before it, and soon all
// 50.
//
// A stack has two halves. The synchronous one ends where the current task began, so work started from a
// queued microtask carries none of its caller's frames. The asynchronous one is what V8 adds after an
// await: the async functions that wait, one behind the other, on the promise of the running one. V8 follows
// that chain through a promise resolved with another promise, so work whose promise merely settles its
// caller's still carried every caller that awaited it. The work's outcome is therefore handed on as a value,
// from an async function whose own promise nothing awaits, and the chain of waiting callers ends there.

/** What the work answered, or what it threw. */
type Outcome<Result> = { readonly result: Result } | { readonly failure: unknown }

// Hands what the work answers or throws to the caller as a value. Nothing awaits this function's promise, and it
// never rejects. Async, so work that throws before it returns its promise fails as one that rejects does.
const handOn = async <Result>(
  work: () => Promise<Result>,
  settle: (outcome: Outcome<Result>) => void,
): Promise<void> => {
  try {
    settle({ result: await work() })
  } catch (error: unknown) {
    settle({ failure: error })
  }
}

/**
 * Do some work on a stack of its own, so each browser call it makes records only the frames below this one.
 * @param work the work.
 * @returns what the work returns, or its failure.
 */
export const onFreshStack = async <Result>(work: () => Promise<Result>): Promise<Result> => {
  const outcome: Outcome<Result> = await new Promise<Outcome<Result>>(
    (settle: (outcome: Outcome<Result>) => void): void => {
      queueMicrotask((): void => {
        void handOn(work, settle)
      })
    },
  )
  if ('failure' in outcome) {
    throw outcome.failure
  }
  return outcome.result
}
