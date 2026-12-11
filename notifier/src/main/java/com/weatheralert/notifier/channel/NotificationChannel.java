package com.weatheralert.notifier.channel;

import com.weatheralert.common.message.ChannelType;

/**
 * One way of telling a user about an alert. Created per alert by {@link NotificationChannelFactory},
 * because each instance holds that alert's target (a URL, an e-mail address).
 */
public interface NotificationChannel {

    ChannelType type();

    /** @throws NotificationDeliveryException if the message could not be delivered */
    void send(NotificationContent content);
}
