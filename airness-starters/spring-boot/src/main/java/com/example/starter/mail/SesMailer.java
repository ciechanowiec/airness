package com.example.starter.mail;

import java.nio.charset.StandardCharsets;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.sesv2.SesV2Client;
import software.amazon.awssdk.services.sesv2.model.Body;
import software.amazon.awssdk.services.sesv2.model.Content;
import software.amazon.awssdk.services.sesv2.model.Destination;
import software.amazon.awssdk.services.sesv2.model.EmailContent;
import software.amazon.awssdk.services.sesv2.model.Message;
import software.amazon.awssdk.services.sesv2.model.SendEmailRequest;

/**
 * Sends each letter through the Amazon SES API, as simple content SES turns into the message itself. The
 * configuration set every letter is recorded under is the default one of the sending identity, so no letter
 * names one.
 */
final class SesMailer implements Mailer, AutoCloseable {

    private static final String CHARSET = StandardCharsets.UTF_8.name();

    private final SesV2Client client;

    private final String from;

    SesMailer(SesV2Client client, String from) {
        this.client = client;
        this.from = from;
    }

    @Override
    public void send(Letter letter) {
        SendEmailRequest request = SendEmailRequest.builder()
            .fromEmailAddress(this.from)
            .destination(Destination.builder().toAddresses(letter.to()).build())
            .content(
                EmailContent.builder()
                    .simple(
                        Message.builder()
                            .subject(text(letter.subject()))
                            .body(Body.builder().text(text(letter.text())).build())
                            .build()
                    ).build()
            ).build();
        try {
            this.deliver(request);
        } catch (SdkException exception) {
            throw new MailRefusedException(exception);
        }
    }

    @Override
    public void close() {
        this.client.close();
    }

    // Whatever SES or the way to it answers, the letter was not taken, so every refusal the SDK names is one.
    private void deliver(SendEmailRequest request) {
        this.client.sendEmail(request);
    }

    private static Content text(String data) {
        return Content.builder().data(data).charset(CHARSET).build();
    }
}
