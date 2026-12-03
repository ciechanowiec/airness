package com.example.starter.audit;

import java.time.Clock;
import org.springframework.stereotype.Component;

/**
 * What writes the audit trail. Every entry is stamped from the application clock and written in the
 * transaction of the change it records, so a change that is rolled back leaves no entry claiming it
 * happened.
 */
@Component
public final class AuditTrail {

    /**
     * Who is recorded as the actor of what the application does on its own, such as writing the accounts of
     * the demonstration at startup.
     */
    public static final String APPLICATION = "application";

    /**
     * Who is recorded as the actor of what the identity provider decided, such as the account a sign-in
     * created or the session it refused to renew.
     */
    public static final String PROVIDER = "identity-provider";

    /**
     * Who is recorded as the actor of a sign-in that was refused before anybody was known.
     */
    public static final String ANONYMOUS = "anonymous";

    /**
     * How wide an actor and a target may be, which is the width of an address, the widest of the values
     * either holds.
     */
    static final int WIDTH = 180;

    private final AuditEventRepository events;

    private final Clock clock;

    /**
     * Writes the trail through the given repository, stamping each entry from the given clock.
     *
     * @param events the audit trail as the database holds it
     * @param clock  the clock every instant of the application is read from
     */
    public AuditTrail(AuditEventRepository events, Clock clock) {
        this.events = events;
        this.clock = clock;
    }

    /**
     * Records that somebody did something to an account or a task.
     *
     * <p>An account and a task are named by their reference, which never changes, so an entry still names
     * the same account after its address has changed and the same task after it was removed. A refused
     * sign-in is named by why the provider or the application refused it instead, because the caller is not
     * yet anybody.
     *
     * @param actor   who did it: their account's reference, {@link #APPLICATION}, {@link #PROVIDER} or
     *                {@link #ANONYMOUS}
     * @param action  what was done
     * @param target  the account or the task it was done to by its reference, or why a sign-in was refused
     * @param outcome how it turned out
     */
    public void write(String actor, AuditAction action, String target, AuditOutcome outcome) {
        this.events.save(
            new AuditEvent(this.clock.instant(), new Deed(fitted(actor), action, fitted(target), outcome))
        );
    }

    // Why a sign-in was refused is as long as whoever answered made it, and the trail keeps the part of it
    // that fits the column rather than refusing to record the attempt at all.
    private static String fitted(String value) {
        return value.length() > WIDTH ? value.substring(0, WIDTH) : value;
    }
}
