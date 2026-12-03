package com.example.starter.identity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.util.Locale;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * How an account is named and reached, as the identity provider last stated it. The address is held once,
 * in one canonical spelling: without surrounding space and in lower case, because two spellings of one
 * address are one mailbox. The bounds are the widths the migration gave the columns.
 *
 * @param email    the address the account is reached at, unique across the application
 * @param fullName the name the account is shown under
 */
@Embeddable
public record UserProfile(
    @Column(name = "email", nullable = false, unique = true, length = EMAIL_LIMIT) String email,

    @Column(name = "full_name", nullable = false, length = NAME_LIMIT) String fullName
) {

    static final int EMAIL_LIMIT = 180;

    static final int NAME_LIMIT = 120;

    /**
     * Stands the empty string in the place of a value that arrived as nothing, holds the address in its
     * canonical spelling, and keeps the name within the width of its column.
     *
     * @param email    the address the account is reached at, or nothing
     * @param fullName the name the account is shown under, or nothing
     */
    public UserProfile(@Nullable String email, @Nullable String fullName) {
        this.email = canonical(Objects.requireNonNullElse(email, ""));
        String name = Objects.requireNonNullElse(fullName, "").strip();
        this.fullName = name.length() > NAME_LIMIT ? name.substring(0, NAME_LIMIT).strip() : name;
    }

    /**
     * Answers a profile nobody has named yet, which is what an account read from no row holds.
     *
     * @return a profile holding nothing
     */
    public static UserProfile unnamed() {
        return new UserProfile("", "");
    }

    /**
     * Answers the canonical spelling of an address, which is how every address is stored and looked up.
     *
     * @param email an address as somebody typed it
     * @return the address without surrounding space and in lower case
     */
    public static String canonical(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }
}
