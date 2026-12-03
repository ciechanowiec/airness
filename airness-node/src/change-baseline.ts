// The commit a change is measured from: the merge-base of HEAD with the default branch of the first remote, read
// from what Git says. change-scope-policy.ts decides which pages the change reaches; this decides what the change
// is measured against, and why a run has nothing to measure against.

/** The default branch a remote names when its own `HEAD` is not recorded. */
const DEFAULT_BRANCH: string = 'main'

/** The remote a clone names first, and the one the baseline is read from when it exists. */
const PREFERRED_REMOTE: string = 'origin'

/**
 * The remote whose default branch is the baseline: `origin` when there is one, otherwise the first.
 * @param remotes the repository's remotes, as `git remote` lists them.
 * @returns the remote, or undefined when the repository has none.
 */
export const baselineRemote = (remotes: readonly string[]): string | undefined =>
  remotes.includes(PREFERRED_REMOTE) ? PREFERRED_REMOTE : remotes[0]

const REMOTES_PREFIX: string = 'refs/remotes/'

/**
 * The remote-tracking branch that stands for the remote's default branch.
 * @param remote the remote.
 * @param symbolicHead what `refs/remotes/<remote>/HEAD` points at, or undefined when it is not recorded.
 * @returns a ref such as `origin/main`.
 */
export const trackingBranch = (remote: string, symbolicHead: string | undefined): string =>
  symbolicHead?.startsWith(`${REMOTES_PREFIX}${remote}/`) === true
    ? symbolicHead.slice(REMOTES_PREFIX.length)
    : `${remote}/${DEFAULT_BRANCH}`

/** What Git said about the baseline. */
export interface BaselineFacts {
  /** The remote-tracking default branch, or undefined when the repository has none. */
  readonly branch: string | undefined
  readonly isShallow: boolean
  /** The merge-base of HEAD with the branch, or undefined when there is none. */
  readonly mergeBase: string | undefined
}

/** The commit a change is measured from, or why there is none. */
export type Baseline =
  | { readonly commit: string; readonly branch: string }
  | { readonly commit: undefined; readonly problem: string }

/**
 * Decide the commit a change is measured from. Local `main` is never it: a commit made on it would be
 * its own baseline and never be checked. A shallow clone may lack the true merge-base, so it has none.
 * @param facts what Git said.
 * @returns the merge-base, or why the sweep has to be complete.
 */
export const changeBaseline = (facts: BaselineFacts): Baseline => {
  if (facts.branch === undefined) {
    return {
      commit: undefined,
      problem: `the repository has no remote-tracking default branch, such as ${PREFERRED_REMOTE}/${DEFAULT_BRANCH}`,
    }
  }
  if (facts.isShallow) {
    return {
      commit: undefined,
      problem: `the clone is shallow, so its merge-base with ${facts.branch} is unknown`,
    }
  }
  return facts.mergeBase === undefined
    ? {
        commit: undefined,
        problem: `HEAD and ${facts.branch} share no merge-base`,
      }
    : { commit: facts.mergeBase, branch: facts.branch }
}
