package com.weatheralert.notifier.channel;

/**
 * Delivery failed: webhook answered non-2xx or timed out, SMTP server unreachable, ...
 * Unchecked; NotificationService records it as FAILED and rethrows it, so Spring AMQP retries the alert.
 */
public class NotificationDeliveryException extends RuntimeException {

    public NotificationDeliveryException(String message, Throwable cause) {
        super(message, cause);
    }
}
