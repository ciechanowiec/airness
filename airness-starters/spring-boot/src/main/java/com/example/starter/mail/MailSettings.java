package com.example.starter.mail;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Where the application's email comes from and which way it goes. Where an SMTP server is named, every letter is
 * sent to it, as to the Mailpit a developer's machine runs. Where none is, every letter goes through the Amazon
 * SES API, signed with the credentials the platform hands the running task in the region it runs in, so no
 * password is stored anywhere. A start without a sender fails rather than sending from an address nobody chose.
 *
 * @param from the address every letter comes from, on a domain the service it goes through accepts
 * @param smtp the SMTP server every letter is sent to, or one without a host for Amazon SES
 */
@Validated
@ConfigurationProperties(prefix = "app.mail", ignoreUnknownFields = false)
public record MailSettings(@NotBlank @Email String from, @NotNull @Valid Smtp smtp) {

    /**
     * An SMTP server that takes the application's letters without signing in and without TLS, which is what
     * a server on the machine or on a private network of containers offers.
     *
     * @param host the name or the address of the server, or empty for none
     * @param port the port it takes letters on
     */
    public record Smtp(@NotNull String host, @Positive int port) {

        /**
         * Answers whether a server is named at all.
         *
         * @return whether the host is given
         */
        public boolean given() {
            return !this.host.isBlank();
        }
    }
}
