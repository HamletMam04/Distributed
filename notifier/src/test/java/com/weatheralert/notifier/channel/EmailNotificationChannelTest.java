package com.weatheralert.notifier.channel;

import com.weatheralert.common.message.ChannelType;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

import static com.weatheralert.notifier.TestAlerts.alert;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/** JavaMailSender is mocked here; the real SMTP path is shown with Mailpit in Docker Compose. */
class EmailNotificationChannelTest {

    private final JavaMailSender mailSender = mock(JavaMailSender.class);
    private final NotificationContent content =
            new NotificationContent("Weather alert: Berlin", "Berlin: temperature 32.4 °C ...", alert(ChannelType.EMAIL, "alice@example.org"));

    @Test
    void sendsPlainTextMailFromTheConfiguredSender() {
        new EmailNotificationChannel(mailSender, "alerts@test.local", "alice@example.org").send(content);

        ArgumentCaptor<SimpleMailMessage> mail = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(mail.capture());
        assertThat(mail.getValue().getFrom()).isEqualTo("alerts@test.local");
        assertThat(mail.getValue().getTo()).containsExactly("alice@example.org");
        assertThat(mail.getValue().getSubject()).isEqualTo("Weather alert: Berlin");
        assertThat(mail.getValue().getText()).isEqualTo("Berlin: temperature 32.4 °C ...");
    }

    @Test
    void smtpFailureIsADeliveryFailure() {
        doThrow(new MailSendException("connection refused")).when(mailSender).send(any(SimpleMailMessage.class));

        assertThatThrownBy(() -> new EmailNotificationChannel(mailSender, "a@b.c", "alice@example.org").send(content))
                .isInstanceOf(NotificationDeliveryException.class)
                .hasMessageContaining("connection refused");
    }
}
