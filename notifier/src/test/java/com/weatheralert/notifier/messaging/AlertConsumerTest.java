package com.weatheralert.notifier.messaging;

import com.weatheralert.common.message.AlertTriggeredMessage;
import com.weatheralert.common.message.ChannelType;
import com.weatheralert.notifier.persistence.NotificationRepository;
import com.weatheralert.notifier.persistence.NotificationStatus;
import com.weatheralert.notifier.service.NotificationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static com.weatheralert.notifier.TestAlerts.alert;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AlertConsumerTest {

    @Mock
    private NotificationService service;
    @Mock
    private NotificationRepository repository;

    private final AlertTriggeredMessage alert = alert(ChannelType.CONSOLE, null);

    @Test
    void newAlertIsDelivered() {
        when(repository.existsByAlertIdAndStatus(alert.alertId(), NotificationStatus.SENT)).thenReturn(false);

        new AlertConsumer(service, repository).onMessage(alert, "cid-1");

        verify(service).deliver(alert);
    }

    @Test
    void alreadySentAlertIsSkipped() {
        when(repository.existsByAlertIdAndStatus(alert.alertId(), NotificationStatus.SENT)).thenReturn(true);

        new AlertConsumer(service, repository).onMessage(alert, "cid-1");

        verify(service, never()).deliver(any());
    }
}
