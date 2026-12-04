package eu.ciechanowiec.airness.governance.commit;

/**
 * The name and email address git recorded for one role of a commit, its author or its committer, exactly
 * as stored, without any mailmap applied, because a mailmap would let a tracked file rename an agent.
 */
record CommitIdentity(String name, String email) {

    @Override
    public String toString() {
        return "%s <%s>".formatted(this.name, this.email);
    }
}
