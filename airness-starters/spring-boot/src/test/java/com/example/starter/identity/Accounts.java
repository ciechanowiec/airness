package com.example.starter.identity;

import com.example.starter.Realm;
import java.util.Locale;
import java.util.UUID;
import lombok.experimental.UtilityClass;

/**
 * The accounts the tests make. Every test makes people of its own, under addresses nobody else uses, because
 * the suite shares one database and one realm and runs in a shuffled order: a test that changed an account
 * another test reads would decide the outcome of whichever test ran next.
 *
 * <p>Nothing here judges anything: every method answers a value, and the tests assert.
 */
@UtilityClass
public final class Accounts {

    /**
     * The password every person the tests make signs in with at the provider. It reaches only a provider the
     * suite started.
     */
    public static final String SECRET = "another-" + "fixture-not-a-secret";

    // The longest part before the at sign an address may have, which the provider holds every address to.
    private static final int MAILBOX_LIMIT = 64;

    /**
     * Answers an address nobody has signed in with yet, cut to the length an address may have before its at
     * sign, which keeps the word and the beginning of the random part that tells it apart.
     *
     * @param who a word saying whose address it is, which keeps a failing test legible
     * @return a fresh address
     */
    public static String fresh(String who) {
        String mailbox = "%s-%s".formatted(who, UUID.randomUUID()).toLowerCase(Locale.ROOT);
        return "%s@example.test".formatted(mailbox.substring(0, Math.min(mailbox.length(), MAILBOX_LIMIT)));
    }

    /**
     * Makes a person of the realm holding the given role, and their account, as their first sign-in through
     * the provider would write it, so a test may act as them at once and sign in as them over HTTP.
     *
     * @param signIns the accounts as the provider describes them
     * @param who     a word saying whose account it is
     * @param role    what the account may do
     * @return the address the account signs in with
     */
    public static String admitted(SignIns signIns, String who, Role role) {
        String email = fresh(who);
        String name = "Test %s".formatted(who);
        String subject = Realm.person(email, name, SECRET, role.name().toLowerCase(Locale.ROOT));
        signIns.admitted(new Claimed(subject, new UserProfile(email, name), true, role));
        return email;
    }
}
