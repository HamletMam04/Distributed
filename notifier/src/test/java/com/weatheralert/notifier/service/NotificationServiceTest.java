package com.weatheralert.notifier.service;

import com.weatheralert.common.message.AlertTriggeredMessage;
import com.weatheralert.common.message.ChannelType;
import com.weatheralert.notifier.channel.NotificationChannel;
import com.weatheralert.notifier.channel.NotificationChannelFactory;
import com.weatheralert.notifier.channel.NotificationContent;
import com.weatheralert.notifier.channel.NotificationDeliveryException;
import com.weatheralert.notifier.persistence.Notification;
import com.weatheralert.notifier.persistence.NotificationRepository;
import com.weatheralert.notifier.persistence.NotificationStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.Optional;

import static com.weatheralert.notifier.TestAlerts.NOW;
import static com.weatheralert.notifier.TestAlerts.alert;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The factory is mocked and hands out a mocked channel: the test is about bookkeeping, not about sending. */
@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

    @Mock
    private NotificationChannelFactory factory;
    @Mock
    private NotificationChannel channel;
    @Mock
    private NotificationRepository repository;

    private NotificationService service;
    private final AlertTriggeredMessage alert = alert(ChannelType.WEBHOOK, "http://hook.test/x");

    @BeforeEach
    void setUp() {
        service = new NotificationService(factory, new NotificationMessageFormatter(), repository,
                Clock.fixed(NOW, ZoneOffset.UTC));
        when(factory.create(ChannelType.WEBHOOK, "http://hook.test/x")).thenReturn(channel);
        when(repository.save(any(Notification.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void firstSuccessfulAttemptIsSavedAsSent() {
        when(repository.findByAlertId(alert.alertId())).thenReturn(Optional.empty());

        Notification result = service.deliver(alert);

        verify(channel).send(any(NotificationContent.class));
        assertThat(result.getStatus()).isEqualTo(NotificationStatus.SENT);
        assertThat(result.getAttempts()).isEqualTo(1);
        assertThat(result.getSentAt()).isEqualTo(NOW);
        assertThat(result.getAlertId()).isEqualTo(alert.alertId());
        assertThat(result.getSubject()).startsWith("Weather alert: Berlin");
    }

    @Test
    void failureIsSavedAsFailedAndRethrownForRetry() {
        when(repository.findByAlertId(alert.alertId())).thenReturn(Optional.empty());
        doThrow(new NotificationDeliveryException("Webhook failed: 503", null)).when(channel).send(any());

        assertThatThrownBy(() -> service.deliver(alert)).isInstanceOf(NotificationDeliveryException.class);

        ArgumentCaptor<Notification> saved = ArgumentCaptor.forClass(Notification.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().getStatus()).isEqualTo(NotificationStatus.FAILED);
        assertThat(saved.getValue().getLastError()).contains("503");
        assertThat(saved.getValue().getAttempts()).isEqualTo(1);
    }

    @Test
    void laterAttemptReusesTheRowAndCountsAttempts() {
        Notification earlier = Notification.forAlert(alert, NOW);
        earlier.startAttempt("s", "b");
        earlier.markFailed("timeout");
        when(repository.findByAlertId(alert.alertId())).thenReturn(Optional.of(earlier));

        Notification result = service.deliver(alert);

        assertThat(result).isSameAs(earlier);
        assertThat(result.getAttempts()).isEqualTo(2);
        assertThat(result.getStatus()).isEqualTo(NotificationStatus.SENT);
        assertThat(result.getLastError()).isNull();
    }
}
