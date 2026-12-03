package com.example.starter.identity;

import jakarta.persistence.Access;
import jakarta.persistence.AccessType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;

/**
 * When an account last signed in, naming the account by its identifier. An account that never signed in,
 * such as one the demonstration wrote, has none.
 *
 * <p>The class is not final and neither are its fields, because Hibernate subclasses a persistent type and
 * writes its fields after the constructor has run. Nothing in this codebase writes one: a later sign-in
 * saves a new instance under the same identifier.
 */
@Entity(name = "LastSignIn")
@Access(AccessType.FIELD)
@Table(name = "user_sign_in")
@Getter
public class LastSignIn {

    @Id
    @Column(name = "user_id", nullable = false, updatable = false)
    private long userId;

    @Column(name = "signed_in_at", nullable = false)
    private Instant signedInAt;

    /**
     * Leaves the record for the persistence provider to fill in from a row it has read.
     */
    protected LastSignIn() {
        this.signedInAt = Instant.EPOCH;
    }

    /**
     * Records that an account signed in.
     *
     * @param userId     the identifier of the account
     * @param signedInAt when it signed in
     */
    public LastSignIn(long userId, Instant signedInAt) {
        this.userId = userId;
        this.signedInAt = signedInAt;
    }
}
