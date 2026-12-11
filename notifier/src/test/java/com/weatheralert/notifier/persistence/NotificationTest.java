package com.weatheralert.notifier.persistence;

import com.weatheralert.common.message.ChannelType;
import org.junit.jupiter.api.Test;

import static com.weatheralert.notifier.TestAlerts.NOW;
import static com.weatheralert.notifier.TestAlerts.alert;
import static org.assertj.core.api.Assertions.assertThat;

class NotificationTest {

    @Test
    void copiesDeliveryDataFromTheAlert() {
        var alert = alert(ChannelType.EMAIL, "alice@example.org");

        Notification n = Notification.forAlert(alert, NOW);

        assertThat(n.getAlertId()).isEqualTo(alert.alertId());
        assertThat(n.getUserId()).isEqualTo("alice");
        assertThat(n.getChannel()).isEqualTo(ChannelType.EMAIL);
        assertThat(n.getTarget()).isEqualTo("alice@example.org");
        assertThat(n.getAttempts()).isZero();
    }

    @Test
    void veryLongErrorsAreCutToTheColumnSize() {
        Notification n = Notification.forAlert(alert(ChannelType.CONSOLE, null), NOW);

        n.markFailed("x".repeat(5_000));

        assertThat(n.getLastError()).hasSize(1_000);
    }
}
