package com.example.starter.mail;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.util.Optional;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.core.SdkSystemSetting;

class MailConfigurationTest {

    private static final String FROM = "no-reply@example.test";

    private static final int SMTP_PORT = 1025;

    // The SDK looks for its region the way it does in Amazon Web Services, where the task's environment names it,
    // and the property it reads first stands in for that while the mailer is made. Nothing is asked of the service.
    private static Mailer inRegion(Supplier<Mailer> made) {
        String property = SdkSystemSetting.AWS_REGION.property();
        Optional<String> before = Optional.ofNullable(System.getProperty(property));
        System.setProperty(property, "eu-central-1");
        try {
            return made.get();
        } finally {
            before.ifPresentOrElse(value -> System.setProperty(property, value), () -> System.clearProperty(property));
        }
    }

    @Test
    void sendsBySmtpWhereTheSettingsNameAServer() {
        Mailer mailer = new MailConfiguration().mailer(
            new MailSettings(FROM, new MailSettings.Smtp("localhost", SMTP_PORT))
        );
        assertInstanceOf(SmtpMailer.class, mailer);
    }

    @Test
    void sendsThroughSesWhereTheSettingsNameNoServer() {
        Mailer chosen = inRegion(
            () -> new MailConfiguration().mailer(new MailSettings(FROM, new MailSettings.Smtp(" ", SMTP_PORT)))
        );
        // The SES mailer holds the client it sends through, which the container closes with the application.
        try (SesMailer mailer = assertInstanceOf(SesMailer.class, chosen)) {
            assertInstanceOf(AutoCloseable.class, mailer);
        }
    }
}
