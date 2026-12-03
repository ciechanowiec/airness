package com.example.starter.identity;

import com.example.starter.web.Named;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.Optional;
import org.springframework.security.core.GrantedAuthority;

/**
 * What an account of the application may do. One role per account. The enum is the one place the roles
 * are declared: every authority string, and every role a security expression names, is read against
 * these constants rather than spelled out beside them, and so is every value the identity provider grants.
 */
public enum Role implements GrantedAuthority, Named {

    /**
     * Keeps tasks of their own, and sees and changes nobody else's.
     */
    USER("identity.role.user", "user"),

    /**
     * Sees and changes every task, and sees the accounts of the application.
     */
    ADMIN("identity.role.admin", "admin");

    private static final String PREFIX = "ROLE_";

    private final String key;

    private final String granted;

    Role(String key, String granted) {
        this.key = key;
        this.granted = granted;
    }

    /**
     * Answers the role the identity provider grants among the given values of its roles claim. A value
     * this application gives no role for is passed over, and where the provider grants both roles, the
     * account holds the one that may do more.
     *
     * @param values the values of the roles claim, as the provider sent them
     * @return the role granted, or nothing where the provider grants none of this application's
     */
    public static Optional<Role> grantedBy(Collection<String> values) {
        return Arrays.stream(values())
            .filter(role -> values.contains(role.granted))
            .max(Comparator.naturalOrder());
    }

    @Override
    public String key() {
        return this.key;
    }

    @Override
    public String getAuthority() {
        return PREFIX + this.name();
    }
}
