package com.jeps.modules.auth;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.jeps.modules.auth.service.impl.EmailServiceImpl;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EmailServiceImplSecurityTest {

    @Test
    void emailDispatchNeverLogsSensitiveTokensOrUrlsWhileDeliveringEmail() throws Exception {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        MimeMessage mime = new MimeMessage(Session.getInstance(new Properties()));
        when(mailSender.createMimeMessage()).thenReturn(mime);

        EmailServiceImpl service = new EmailServiceImpl();
        ReflectionTestUtils.setField(service, "mailSender", mailSender);
        ReflectionTestUtils.setField(service, "configuredUsername", "noreply@jeps-nfr.test");
        ReflectionTestUtils.setField(service, "configuredPassword", "synthetic-test-pass");

        Logger logger = (Logger) LoggerFactory.getLogger(EmailServiceImpl.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            String resetSecret = "SECRET_RESET_TOKEN_ABC987";
            String changeSecret = "SECRET_CHANGE_TOKEN_XYZ654";
            String regSecret = "SECRET_REG_TOKEN_QRS321";

            service.sendPasswordResetEmail("u1@jeps.test", "http://127.0.0.1:8081/auth/reset-password?token=" + resetSecret);
            service.sendEmailChangeVerificationEmail("u2@jeps.test", "User Two", "http://127.0.0.1:8081/profile/verify-email?token=" + changeSecret);
            service.sendRegistrationVerificationEmail("u3@jeps.test", "User Three", "http://127.0.0.1:8081/auth/verify-email?token=" + regSecret);

            verify(mailSender, org.mockito.Mockito.times(3)).send(any(MimeMessage.class));

            String allLogs = appender.list.stream()
                    .map(ILoggingEvent::getFormattedMessage)
                    .reduce("", (a, b) -> a + "\n" + b);

            assertThat(allLogs).doesNotContain(resetSecret, changeSecret, regSecret, "?token=");
            assertThat(allLogs).contains("Password reset email sent successfully via SMTP to: u1@jeps.test");
            assertThat(allLogs).contains("Email change verification email sent successfully via SMTP to: u2@jeps.test");
            assertThat(allLogs).contains("Registration verification email sent successfully via SMTP to: u3@jeps.test");
        } finally {
            logger.detachAppender(appender);
        }
    }
}
