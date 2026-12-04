package com.example.starter.mail;

import org.springframework.mail.MailException;
import org.springframework.mail.MailSender;
import org.springframework.mail.SimpleMailMessage;

/**
 * Sends each letter by SMTP, through the given sender.
 */
final class SmtpMailer implements Mailer {

    private final MailSender sender;

    private final String from;

    SmtpMailer(MailSender sender, String from) {
        this.sender = sender;
        this.from = from;
    }

    @Override
    public void send(Letter letter) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(this.from);
        message.setTo(letter.to());
        message.setSubject(letter.subject());
        message.setText(letter.text());
        try {
            this.sender.send(message);
        } catch (MailException exception) {
            throw new MailRefusedException(exception);
        }
    }
}
