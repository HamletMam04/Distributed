package com.weatheralert.notifier.channel;

import com.weatheralert.common.message.ChannelType;
import com.weatheralert.notifier.config.NotifierProperties;
import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.Mockito.mock;

class NotificationChannelFactoryTest {

    private final NotificationChannelFactory factory = new NotificationChannelFactory(
            RestClient.builder(), mock(JavaMailSender.class),
            new NotifierProperties("alerts@test.local", Duration.ofSeconds(3)));

    @Test
    void consoleNeedsNoTarget() {
        assertThat(factory.create(ChannelType.CONSOLE, null)).isInstanceOf(ConsoleNotificationChannel.class);
    }

    @Test
    void webhookGetsItsUrl() {
        NotificationChannel channel = factory.create(ChannelType.WEBHOOK, " https://hooks.example.org/a?b=c ");

        assertThat(channel).isInstanceOf(WebhookNotificationChannel.class);
        assertThat(((WebhookNotificationChannel) channel).target()).isEqualTo(URI.create("https://hooks.example.org/a?b=c"));
    }

    @Test
    void emailGetsItsAddress() {
        NotificationChannel channel = factory.create(ChannelType.EMAIL, "alice@example.org");

        assertThat(channel).isInstanceOf(EmailNotificationChannel.class);
        assertThat(((EmailNotificationChannel) channel).to()).isEqualTo("alice@example.org");
    }

    @Test
    void eachCallCreatesANewChannel() {
        assertThat(factory.create(ChannelType.WEBHOOK, "http://a.test"))
                .isNotSameAs(factory.create(ChannelType.WEBHOOK, "http://a.test"));
    }

    @Test
    void unusableTargetsAreRejected() {
        assertThatIllegalArgumentException().isThrownBy(() -> factory.create(ChannelType.WEBHOOK, null));
        assertThatIllegalArgumentException().isThrownBy(() -> factory.create(ChannelType.WEBHOOK, "not a url"));
        assertThatIllegalArgumentException().isThrownBy(() -> factory.create(ChannelType.WEBHOOK, "ftp://files.test/x"));
        assertThatIllegalArgumentException().isThrownBy(() -> factory.create(ChannelType.EMAIL, " "));
    }
}
