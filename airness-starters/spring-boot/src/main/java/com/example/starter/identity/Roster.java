package com.example.starter.identity;

import com.example.starter.TransactionTimeout;
import com.example.starter.media.MediaView;
import com.example.starter.web.Listing;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Every account of the application, as the page that lists them reads it. The identity provider owns the
 * people, so the list only reads: who has an account, what the provider last granted each, and when each
 * last signed in. Reading here is an administrator's alone. Nothing persistent leaves this class.
 *
 * <p>The guard sits on the class, so a method added beside the one here is an administrator's too. The class
 * is not final because the container wraps it in a proxy, which is a subclass, and both the transaction and
 * the authorization are applied by that proxy.
 */
@Service
@PreAuthorize("hasRole('ADMIN')")
public class Roster {

    // Twenty rows fit on a screen without scrolling past the head of the table.
    private static final int PAGE_SIZE = 20;

    private final UserRepository repository;

    private final LastSignInRepository lastSignIns;

    private final Portraits portraits;

    private final Clock clock;

    /**
     * Reads the accounts through the given repositories.
     *
     * @param repository  the accounts as the database holds them
     * @param lastSignIns when each account last signed in
     * @param portraits   the pictures the accounts are shown with
     * @param clock       the clock whose zone the application keeps
     */
    public Roster(UserRepository repository, LastSignInRepository lastSignIns, Portraits portraits, Clock clock) {
        this.repository = repository;
        this.lastSignIns = lastSignIns;
        this.portraits = portraits;
        this.clock = clock;
    }

    /**
     * Answers one page of every account.
     *
     * @param page which page of the list to read, counted from one
     * @return that page of the accounts
     */
    @Transactional(readOnly = true, timeout = TransactionTimeout.SECONDS)
    public Listing<UserView> people(int page) {
        Page<User> found = this.repository.admitted(Listing.request(page, PAGE_SIZE, Sort.unsorted()));
        List<Long> identifiers = found.getContent().stream().map(User::getId).toList();
        Map<Long, MediaView> drawn = this.portraits.of(identifiers);
        Map<Long, LocalDateTime> seen = this.lastSignIns.findAllById(identifiers)
            .stream()
            .collect(
                Collectors.toMap(
                    LastSignIn::getUserId,
                    last -> LocalDateTime.ofInstant(last.getSignedInAt(), this.clock.getZone())
                )
            );
        List<UserView> views = found.getContent()
            .stream()
            .map(
                user -> new UserView(
                    user.getProfile(), user.getRole(), drawn.getOrDefault(user.getId(), MediaView.NONE),
                    seen.get(user.getId())
                )
            ).toList();
        return Listing.of(found, views);
    }
}
