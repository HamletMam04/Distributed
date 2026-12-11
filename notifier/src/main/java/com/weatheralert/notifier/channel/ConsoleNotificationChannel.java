package com.weatheralert.notifier.channel;

import com.weatheralert.common.message.ChannelType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Writes the alert to the notifier's log. Cannot fail. Useful for demos: {@code docker compose logs notifier}. */
public class ConsoleNotificationChannel implements NotificationChannel {

    private static final Logger log = LoggerFactory.getLogger(ConsoleNotificationChannel.class);

    @Override
    public ChannelType type() {
        return ChannelType.CONSOLE;
    }

    @Override
    public void send(NotificationContent content) {
        log.info("ALERT for {}: {} | {}", content.alert().userId(), content.subject(), content.body());
    }
}
