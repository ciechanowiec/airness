package com.example.starter.identity;

import com.example.starter.TransactionTimeout;
import com.example.starter.audit.AuditAction;
import com.example.starter.audit.AuditOutcome;
import com.example.starter.audit.AuditTrail;
import java.time.Clock;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The accounts as the identity provider describes them, and every sign-in, sign-out and ended session, as
 * the application records them. It runs while a reader is being signed in or out, before or after anybody
 * holds a role, so it guards nothing: what it writes is decided by what the provider answered, never by a
 * caller.
 *
 * <p>A reader is known in the application by their address, so a sign-in is let in only where the provider
 * verified that the address belongs to the person signing in: an unverified address is one anybody may type
 * into a provider that lets people register. An account is found by the subject the provider names the
 * person with. An account no sign-in has bound yet, such as one the demonstration wrote, is bound by its
 * address. Every sign-in brings the name, the address and the role up to what the provider says, and the
 * audit trail records what changed.
 *
 * <p>The class is not final because the container wraps it in a proxy, which is a subclass, and the
 * transaction is applied by that proxy.
 */
@Service
public class SignIns {

    private final UserRepository repository;

    private final LastSignInRepository lastSignIns;

    private final AuditTrail trail;

    private final Clock clock;

    /**
     * Writes the accounts through the given repositories and records through the given trail.
     *
     * @param repository  the accounts as the database holds them
     * @param lastSignIns when each account last signed in
     * @param trail       what records every outcome
     * @param clock       the clock every instant of the application is read from
     */
    public SignIns(UserRepository repository, LastSignInRepository lastSignIns, AuditTrail trail, Clock clock) {
        this.repository = repository;
        this.lastSignIns = lastSignIns;
        this.trail = trail;
        this.clock = clock;
    }

    /**
     * Answers the account of the person the provider describes, created or brought up to date.
     *
     * @param claimed what the provider said about the person it signed in
     * @return the account, as it now stands
     * @throws IllegalStateException when the provider did not verify the address it gives, or another account
     *                               already has it, which a sign-in may not take over
     */
    @Transactional(readOnly = false, timeout = TransactionTimeout.SECONDS)
    public User admitted(Claimed claimed) {
        if (!claimed.verified()) {
            throw new IllegalStateException(
                "The provider did not verify the address %s".formatted(claimed.profile().email())
            );
        }
        return this.repository.findBySubject(claimed.subject())
            .or(() -> this.unbound(claimed))
            .map(account -> this.restated(account, claimed))
            .orElseGet(() -> this.created(claimed));
    }

    /**
     * Writes an account that no sign-in has bound yet, which the first sign-in of the person at that address
     * binds, as the demonstration writes its people before anybody has signed in.
     *
     * @param profile how the account is named and reached
     * @param role    what the account may do until the provider says otherwise
     * @return the account written
     * @throws IllegalStateException when an account already has that address
     */
    @Transactional(readOnly = false, timeout = TransactionTimeout.SECONDS)
    public User awaiting(UserProfile profile, Role role) {
        this.refuseTaken(profile.email());
        User account = this.repository.save(new User(User.UNBOUND, profile, role, this.clock.instant()));
        String target = account.getReference().toString();
        this.trail.write(AuditTrail.APPLICATION, AuditAction.ACCOUNT_CREATED, target, AuditOutcome.SUCCEEDED);
        return account;
    }

    /**
     * Answers whether an account has the given address.
     *
     * @param email the address in its canonical spelling
     * @return whether an account at that address exists
     */
    @Transactional(readOnly = true, timeout = TransactionTimeout.SECONDS)
    public boolean known(String email) {
        return this.repository.existsByProfileEmail(email);
    }

    /**
     * Records that the account at the given address signed in.
     *
     * @param email the address the reader signed in under
     */
    @Transactional(readOnly = false, timeout = TransactionTimeout.SECONDS)
    public void succeeded(String email) {
        this.repository.findByProfileEmail(UserProfile.canonical(email)).ifPresent(
            account -> this.lastSignIns.save(new LastSignIn(account.getId(), this.clock.instant()))
        );
        String target = this.named(email);
        this.trail.write(target, AuditAction.SIGN_IN, target, AuditOutcome.SUCCEEDED);
    }

    /**
     * Records that a sign-in was refused, by the provider or by the application.
     *
     * @param reason why it was refused, such as the error code of the answer
     */
    @Transactional(readOnly = false, timeout = TransactionTimeout.SECONDS)
    public void refused(String reason) {
        this.trail.write(AuditTrail.ANONYMOUS, AuditAction.SIGN_IN, reason, AuditOutcome.REFUSED);
    }

    /**
     * Records that the account at the given address signed out.
     *
     * @param email the address the reader was signed in under
     */
    @Transactional(readOnly = false, timeout = TransactionTimeout.SECONDS)
    public void signedOut(String email) {
        String target = this.named(email);
        this.trail.write(target, AuditAction.SIGN_OUT, target, AuditOutcome.SUCCEEDED);
    }

    /**
     * Records that the provider refused to renew a session of the account at the given address, which
     * ended it.
     *
     * @param email the address the reader was signed in under
     */
    @Transactional(readOnly = false, timeout = TransactionTimeout.SECONDS)
    public void ended(String email) {
        this.trail.write(AuditTrail.PROVIDER, AuditAction.SESSION_ENDED, this.named(email), AuditOutcome.SUCCEEDED);
    }

    // An account no sign-in has bound, at the address the provider verified.
    private Optional<User> unbound(Claimed claimed) {
        return this.repository.findByProfileEmail(claimed.profile().email())
            .filter(account -> User.UNBOUND.equals(account.getSubject()));
    }

    private User restated(User account, Claimed claimed) {
        User restated = account.describedBy(claimed);
        boolean renamed = differ(account.getSubject(), restated.getSubject())
            || differ(account.getProfile(), restated.getProfile());
        boolean reassigned = account.getRole() != restated.getRole();
        User kept = account;
        if (renamed || reassigned) {
            kept = this.saved(account, restated);
            this.recordRestatement(kept, renamed, reassigned);
        }
        return kept;
    }

    // An account may move only to an address no other account has.
    private User saved(User account, User restated) {
        if (differ(account.getProfile().email(), restated.getProfile().email())) {
            this.refuseTaken(restated.getProfile().email());
        }
        return this.repository.save(restated);
    }

    // A change of name, address or subject is recorded apart from a change of role, so a change of what an
    // account may do is never read as a change of its name.
    private void recordRestatement(User account, boolean renamed, boolean reassigned) {
        String target = account.getReference().toString();
        if (renamed) {
            this.trail.write(AuditTrail.PROVIDER, AuditAction.ACCOUNT_RESTATED, target, AuditOutcome.SUCCEEDED);
        }
        if (reassigned) {
            this.trail.write(AuditTrail.PROVIDER, AuditAction.ROLE_CHANGED, target, AuditOutcome.SUCCEEDED);
        }
    }

    private static boolean differ(Object before, Object after) {
        return !before.equals(after);
    }

    private User created(Claimed claimed) {
        this.refuseTaken(claimed.profile().email());
        User account = this.repository.save(
            new User(claimed.subject(), claimed.profile(), claimed.role(), this.clock.instant())
        );
        String target = account.getReference().toString();
        this.trail.write(AuditTrail.PROVIDER, AuditAction.ACCOUNT_CREATED, target, AuditOutcome.SUCCEEDED);
        return account;
    }

    private void refuseTaken(String email) {
        if (this.repository.existsByProfileEmail(email)) {
            throw new IllegalStateException("Another account already has the address %s".formatted(email));
        }
    }

    // How the trail names the account at an address: by its reference, or by the address where no account
    // has it any longer.
    private String named(String email) {
        String canonical = UserProfile.canonical(email);
        return this.repository.findByProfileEmail(canonical)
            .map(account -> account.getReference().toString())
            .orElse(canonical);
    }
}
