package com.example.starter.identity;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * When the accounts last signed in, as the database holds it, one row per account at most, under the
 * account's identifier.
 */
public interface LastSignInRepository extends JpaRepository<LastSignIn, Long> {
}
