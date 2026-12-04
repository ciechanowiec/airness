package eu.ciechanowiec.airness.governance.commit;

/**
 * One commit reachable from the history: its hash, its author and committer, parsed {@link CommitMessage},
 * change statistics, and whether its topology makes it a merge.
 */
record Commit(
    String sha, CommitIdentity author, CommitIdentity committer, CommitMessage message, DiffStat stat, boolean merge
) {
}
