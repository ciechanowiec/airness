package com.example.starter.mail;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.sesv2.SesV2Client;
import software.amazon.awssdk.services.sesv2.model.MessageRejectedException;
import software.amazon.awssdk.services.sesv2.model.SendEmailRequest;
import software.amazon.awssdk.services.sesv2.model.SendEmailResponse;

class SesMailerTest {

    private static final String FROM = "no-reply@example.test";

    private static final Letter LETTER = new Letter("reader@example.test", "Hello", "It arrived.");

    @Test
    void sendsTheLetterAsSimpleContentFromTheApplicationsAddress() {
        try (Ses service = new Ses(Optional.empty()); SesMailer mailer = new SesMailer(service, FROM)) {
            mailer.send(LETTER);
            SendEmailRequest sent = service.requests().getFirst();
            assertAll(
                () -> assertEquals(1, service.requests().size()),
                () -> assertEquals(FROM, sent.fromEmailAddress()),
                () -> assertEquals(List.of(LETTER.to()), sent.destination().toAddresses()),
                () -> assertEquals(LETTER.subject(), sent.content().simple().subject().data()),
                () -> assertEquals(LETTER.text(), sent.content().simple().body().text().data()),
                () -> assertEquals("UTF-8", sent.content().simple().body().text().charset())
            );
        }
    }

    @Test
    void saysTheLetterWasNotTakenWhenTheServiceRefusesIt() {
        SdkException refusal = MessageRejectedException.builder().message("Email address is not verified.").build();
        try (Ses service = new Ses(Optional.of(refusal)); SesMailer mailer = new SesMailer(service, FROM)) {
            MailRefusedException failure = assertThrows(MailRefusedException.class, () -> mailer.send(LETTER));
            assertEquals(refusal, failure.getCause());
        }
    }

    @Test
    void closesTheClientItSendsThrough() {
        try (Ses service = new Ses(Optional.empty())) {
            new SesMailer(service, FROM).close();
            assertTrue(service.closed());
        }
    }

    // The SES API as the mailer reaches it, answering every letter with an identifier or refusing it, and
    // reaching no network at all.
    private static final class Ses implements SesV2Client {

        private final List<SendEmailRequest> requests;

        private final Optional<SdkException> refusal;

        private final AtomicBoolean closed;

        private Ses(Optional<SdkException> refusal) {
            this.requests = new ArrayList<>();
            this.refusal = refusal;
            this.closed = new AtomicBoolean();
        }

        @Override
        public SendEmailResponse sendEmail(SendEmailRequest request) {
            this.refusal.ifPresent(
                answer -> {
                    throw answer;
                }
            );
            this.requests.add(request);
            return SendEmailResponse.builder().messageId("sent").build();
        }

        private List<SendEmailRequest> requests() {
            return List.copyOf(this.requests);
        }

        private boolean closed() {
            return this.closed.get();
        }

        @Override
        public String serviceName() {
            return SERVICE_NAME;
        }

        @Override
        public void close() {
            this.closed.set(true);
        }
    }
}
