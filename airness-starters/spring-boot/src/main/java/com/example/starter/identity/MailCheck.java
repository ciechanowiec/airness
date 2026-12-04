package com.example.starter.identity;

import java.util.Locale;
import lombok.extern.slf4j.Slf4j;
import com.example.starter.TransactionTimeout;
import com.example.starter.audit.AuditAction;
import com.example.starter.audit.AuditOutcome;
import com.example.starter.audit.AuditTrail;
import com.example.starter.mail.Letter;
import com.example.starter.mail.MailRefusedException;
import com.example.starter.mail.Mailer;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sends an administrator a short email at their own address, in the language they read the application in,
 * which proves the application delivers mail the way it is deployed to send it, such as after a deployment.
 * Nobody else is ever written to, so the letter names no recipient a caller could choose. Every attempt is
 * recorded in the audit trail, delivered or not.
 *
 * <p>The guard sits on the class, so a method added beside the one here is an administrator's too. The class
 * is not final because the container wraps it in a proxy, which is a subclass, and both the transaction and
 * the authorization are applied by that proxy.
 */
@Slf4j
@Service
@PreAuthorize("hasRole('ADMIN')")
public class MailCheck {

    private final Mailer mailer;

    private final Owners owners;

    private final AuditTrail trail;

    private final MessageSource messages;

    /**
     * Sends the letters through the given mailer and records them in the given trail.
     *
     * @param mailer   the way the application's email goes
     * @param owners   the accounts, which know the reader's own
     * @param trail    the audit trail every attempt is recorded in
     * @param messages the wording of the letter, in every language the application speaks
     */
    public MailCheck(Mailer mailer, Owners owners, AuditTrail trail, MessageSource messages) {
        this.mailer = mailer;
        this.owners = owners;
        this.trail = trail;
        this.messages = messages;
    }

    /**
     * Sends the signed-in administrator a test email at their own address.
     *
     * @return whether the server or the service it went through took the letter
     * @throws IllegalStateException when the reader of the request has no account
     */
    @Transactional(readOnly = false, timeout = TransactionTimeout.SECONDS)
    public boolean send() {
        String reader = this.owners.readerReference().toString();
        String address = Reader.email().orElseThrow(() -> new IllegalStateException("Nobody has signed in"));
        Locale language = LocaleContextHolder.getLocale();
        Letter letter = new Letter(
            address, this.messages.getMessage("mail.test.subject", null, language),
            this.messages.getMessage("mail.test.text", null, language)
        );
        try {
            this.mailer.send(letter);
        } catch (MailRefusedException exception) {
            log.warn("A test email to the account {} was not delivered", reader, exception);
            this.trail.write(reader, AuditAction.TEST_EMAIL, reader, AuditOutcome.REFUSED);
            return false;
        }
        this.trail.write(reader, AuditAction.TEST_EMAIL, reader, AuditOutcome.SUCCEEDED);
        return true;
    }
}
