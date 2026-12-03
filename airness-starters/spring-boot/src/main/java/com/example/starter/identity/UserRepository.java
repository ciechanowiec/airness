package com.example.starter.identity;

import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

/**
 * The accounts as the database holds them.
 */
public interface UserRepository extends JpaRepository<User, Long> {

    /**
     * Answers the account at the given address.
     *
     * @param email the address in its canonical spelling
     * @return the account at that address, or nothing when no account has it
     */
    Optional<User> findByProfileEmail(String email);

    /**
     * Answers the account the identity provider names with the given subject.
     *
     * @param subject the subject the provider names the person with
     * @return the account bound to that subject, or nothing when no sign-in has bound one
     */
    Optional<User> findBySubject(String subject);

    /**
     * Answers whether an account is at the given address.
     *
     * @param email the address in its canonical spelling
     * @return whether an account at that address exists
     */
    boolean existsByProfileEmail(String email);

    /**
     * Answers one page of every account, by the name each is shown under.
     *
     * @param page which accounts to read, and how many
     * @return that page of the accounts
     */
    @Query(
        """
            SELECT account FROM User account
            ORDER BY account.profile.fullName ASC, account.id ASC
            """
    )
    Page<User> admitted(Pageable page);
}
