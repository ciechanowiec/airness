package com.example.starter.mail;

import java.time.Duration;
import java.util.Properties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.services.sesv2.SesV2Client;

/**
 * The way the application's email goes, chosen once from the settings: by SMTP where they name a server, and
 * through the Amazon SES API where they name none. The SES client is told neither its region nor its
 * credentials, so the SDK finds both the way it always looks, which in Amazon Web Services are the region the
 * task runs in and the role it holds. Neither way is asked anything until a letter is sent, so whether the
 * server or the service answers never decides whether the application starts.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(MailSettings.class)
final class MailConfiguration {

    private static final Duration CONNECTING = Duration.ofSeconds(5);

    private static final Duration READING = Duration.ofSeconds(20);

    // A letter waits for a server no longer than for any other request, rather than for ever, which is what
    // Jakarta Mail waits by default.
    private static final String WAITING = Long.toString(READING.toMillis());

    @Bean
    Mailer mailer(MailSettings settings) {
        if (settings.smtp().given()) {
            return new SmtpMailer(sender(settings.smtp()), settings.from());
        }
        SesV2Client client = SesV2Client.builder()
            .httpClientBuilder(UrlConnectionHttpClient.builder().connectionTimeout(CONNECTING).socketTimeout(READING))
            .build();
        return new SesMailer(client, settings.from());
    }

    private static JavaMailSenderImpl sender(MailSettings.Smtp smtp) {
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost(smtp.host());
        sender.setPort(smtp.port());
        Properties properties = new Properties();
        properties.setProperty("mail.smtp.connectiontimeout", Long.toString(CONNECTING.toMillis()));
        properties.setProperty("mail.smtp.timeout", WAITING);
        properties.setProperty("mail.smtp.writetimeout", WAITING);
        sender.setJavaMailProperties(properties);
        return sender;
    }
}
