package com.example.starter.identity;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthorizationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

/**
 * How long a session lasts, and how it stays one the identity provider still stands behind. It is asked at
 * every request of a signed-in reader, after the session is read and before anything is decided about the
 * request.
 *
 * <p>A session ends 8 hours after its sign-in, whatever the reader does, and after 30 minutes without a
 * request, which the configuration of the session itself states. The provider's access token lasts 5
 * minutes, and once it has lapsed, or is a minute from lapsing, the request renews it with the refresh
 * token. The provider's answer brings the account and the reader's role up to date. A renewal the provider
 * refuses, as it refuses a person it has disabled or whose sessions it ended, ends every session of the
 * reader and sends them to the sign-in page. A provider that cannot be asked refuses the request alone and
 * keeps the session, so a moment of the provider being away signs nobody out.
 *
 * <p>It runs as a filter of the security chain alone, which {@link WebSecurity} places it in. It is no filter
 * of its own, so the container does not run it a second time outside the chain.
 */
@Component
public final class SessionPolicy {

    /**
     * The name of the session attribute holding the instant the session began.
     */
    static final String BEGAN = SessionPolicy.class.getName() + ".BEGAN";

    private static final Duration LIMIT = Duration.ofHours(8);

    // The error codes under which no answer of the provider arrived, or none that could be read: the token
    // endpoint or the user information endpoint was not reached, or answered with something other than an
    // OAuth 2.0 answer.
    private static final String UNREACHED = "invalid_token_response";

    private static final Set<String> UNANSWERED = Set.of(UNREACHED, "invalid_user_info_response");

    private final OAuth2AuthorizedClientManager clients;

    private final SignIns signIns;

    private final Sessions sessions;

    private final Clock clock;

    /**
     * Holds every session to the policy.
     *
     * @param clients  the tokens of every reader, which renews them with the provider
     * @param signIns  what records a session the provider refused to renew
     * @param sessions every session of every reader
     * @param clock    the clock the age of a session is read from
     */
    public SessionPolicy(OAuth2AuthorizedClientManager clients, SignIns signIns, Sessions sessions, Clock clock) {
        this.clients = clients;
        this.signIns = signIns;
        this.sessions = sessions;
        this.clock = clock;
    }

    /**
     * Ends a session past its limit or refused by the provider, refuses a request the provider could not be
     * asked about, and lets every other request on. A request the container dispatches again within one, such
     * as to the failure page, has been held to the policy already.
     *
     * @param request  the request
     * @param response the response
     * @param chain    the filters and the handler after this one
     * @throws IOException      when the response cannot be written
     * @throws ServletException when the request is not HTTP, or a later filter or the handler fails
     */
    public void filter(
        ServletRequest request, ServletResponse response, FilterChain chain
    ) throws IOException, ServletException {
        if (!(request instanceof HttpServletRequest asked && response instanceof HttpServletResponse answer)) {
            throw new ServletException("A session is held to its limits over HTTP alone");
        }
        Optional<OAuth2AuthenticationToken> reader = Optional.ofNullable(
            SecurityContextHolder.getContext().getAuthentication()
        ).filter(OAuth2AuthenticationToken.class::isInstance)
            .map(OAuth2AuthenticationToken.class::cast)
            .filter(_ -> request.getDispatcherType() == DispatcherType.REQUEST);
        boolean held = reader.isEmpty() || this.held(asked, answer, reader.orElseThrow());
        if (held) {
            chain.doFilter(request, response);
        }
    }

    // Whether the session of the reader holds, which it does when it is within its limit and the provider
    // renewed it or had no need to. Where it does not, the response is already written.
    private boolean held(
        HttpServletRequest request, HttpServletResponse response, OAuth2AuthenticationToken reader
    ) throws IOException {
        boolean lapsed = this.lapsed(request.getSession(false));
        Optional<OAuth2Error> refusal = lapsed ? Optional.empty() : this.renewal(request, response, reader);
        if (lapsed) {
            this.signOut(request, response, reader);
        } else if (refusal.isPresent()) {
            this.refused(refusal.orElseThrow(), request, response, reader);
        }
        return !lapsed && refusal.isEmpty();
    }

    // A session that was never noted as begun is one this policy cannot vouch for, so it ends as well.
    private boolean lapsed(@Nullable HttpSession session) {
        return Optional.ofNullable(session)
            .map(current -> current.getAttribute(BEGAN))
            .filter(Instant.class::isInstance)
            .map(Instant.class::cast)
            .map(began -> !this.clock.instant().isBefore(began.plus(LIMIT)))
            .orElse(true);
    }

    // Renews the tokens of the reader where they have lapsed, and answers why the provider refused, if it did.
    // A provider that could not be asked at all is answered as unanswered.
    private Optional<OAuth2Error> renewal(
        HttpServletRequest request, HttpServletResponse response, OAuth2AuthenticationToken reader
    ) {
        Optional<OAuth2Error> refusal = Optional.empty();
        try {
            this.clients.authorize(
                OAuth2AuthorizeRequest.withClientRegistrationId(reader.getAuthorizedClientRegistrationId())
                    .principal(reader)
                    .attribute(HttpServletRequest.class.getName(), request)
                    .attribute(HttpServletResponse.class.getName(), response)
                    .build()
            );
        } catch (OAuth2AuthorizationException exception) {
            refusal = Optional.of(exception.getError());
        } catch (OAuth2AuthenticationException exception) {
            refusal = Optional.of(exception.getError());
        } catch (RestClientException _) {
            refusal = Optional.of(new OAuth2Error(UNREACHED));
        }
        return refusal;
    }

    private void refused(
        OAuth2Error refusal, HttpServletRequest request, HttpServletResponse response, OAuth2AuthenticationToken reader
    ) throws IOException {
        if (UNANSWERED.contains(refusal.getErrorCode())) {
            response.sendError(HttpStatus.SERVICE_UNAVAILABLE.value());
        } else {
            this.signIns.ended(reader.getName());
            this.sessions.end(reader.getName());
            this.signOut(request, response, reader);
        }
    }

    private void signOut(
        HttpServletRequest request, HttpServletResponse response, OAuth2AuthenticationToken reader
    ) throws IOException {
        new SecurityContextLogoutHandler().logout(request, response, reader);
        response.sendRedirect(request.getContextPath() + LoginPages.ENDED);
    }
}
