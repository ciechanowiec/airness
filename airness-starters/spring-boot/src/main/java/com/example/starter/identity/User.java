package com.example.starter.identity;

import jakarta.persistence.Access;
import jakarta.persistence.AccessType;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;

/**
 * An account that signs in to the application through the identity provider.
 *
 * <p>The class is not final and neither are its fields, because Hibernate subclasses a persistent type
 * and writes its fields after the constructor has run. Nothing in this codebase writes one: a change of
 * any kind produces a new instance carrying the same identity, which the application layer saves.
 *
 * <p>The provider owns the person: their password, whether they may sign in at all, and the role the
 * application gives them. The account holds what the provider said at the last sign-in, under the subject
 * the provider names the person with, which no change of address changes. An account written before
 * anybody signed in under it, as the demonstration writes its people, holds an empty subject until the
 * first sign-in binds it.
 *
 * <p>An account is never removed, so every task it kept and every audit entry naming it points at an
 * account that still exists.
 *
 * <p>Equality reads the reference rather than the generated identifier, so an account held in a set
 * before it is written is still found in that set afterwards.
 */
@Entity(name = "User")
@Access(AccessType.FIELD)
@Table(name = "app_user")
@Getter
public class User {

    /**
     * The subject of an account no sign-in has bound yet.
     */
    static final String UNBOUND = "";

    private static final int SUBJECT_LIMIT = 255;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false, updatable = false)
    private long id;

    @Column(name = "reference", nullable = false, unique = true, updatable = false)
    private UUID reference;

    @Column(name = "sub", nullable = false, length = SUBJECT_LIMIT)
    private String subject;

    @Embedded
    private UserProfile profile;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false)
    private Role role;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /**
     * Leaves the account for the persistence provider to fill in from a row it has read.
     */
    protected User() {
        this.reference = UUID.randomUUID();
        this.subject = UNBOUND;
        this.profile = UserProfile.unnamed();
        this.role = Role.USER;
        this.createdAt = Instant.EPOCH;
    }

    // The one way an account is restated. The identity and the day it was admitted are taken from the
    // account being changed, and everything else from the values given.
    private User(User source, String subject, UserProfile profile, Role role) {
        this.id = source.id;
        this.reference = source.reference;
        this.subject = subject;
        this.profile = profile;
        this.role = role;
        this.createdAt = source.createdAt;
    }

    /**
     * Admits an account to the application.
     *
     * @param subject   the subject the provider names the person with, or {@link #UNBOUND}
     * @param profile   how the account is named and reached
     * @param role      what the account may do
     * @param createdAt when the account was admitted
     */
    public User(String subject, UserProfile profile, Role role, Instant createdAt) {
        this.reference = UUID.randomUUID();
        this.subject = subject;
        this.profile = profile;
        this.role = role;
        this.createdAt = createdAt;
    }

    /**
     * Answers this account as the provider describes it now.
     *
     * @param claimed what the provider said at a sign-in
     * @return the restated account, which the application layer saves over this one
     */
    public User describedBy(Claimed claimed) {
        return new User(this, claimed.subject(), claimed.profile(), claimed.role());
    }

    /**
     * Answers whether the given object is the same account, which is decided by the reference.
     *
     * @param other the object to compare this account with
     * @return whether the two are the same account
     */
    @Override
    public boolean equals(Object other) {
        return other instanceof User user && this.reference.equals(user.reference);
    }

    /**
     * Answers the hash that follows the reference this account is known by.
     *
     * @return the hash of this account
     */
    @Override
    public int hashCode() {
        return this.reference.hashCode();
    }
}
