package com.example.starter.mail;

/**
 * Sends the application's email. Which way it goes, by SMTP or through Amazon SES, is decided once, by the
 * settings the application starts with, so nothing that sends a letter knows or asks.
 */
@FunctionalInterface
public interface Mailer {

    /**
     * Sends the given letter from the application's own address.
     *
     * @param letter what is sent, and to whom
     * @throws MailRefusedException when the server or the service the letter goes through does not take it
     */
    void send(Letter letter);
}
