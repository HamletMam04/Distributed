package com.weatheralert.notifier.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Settings under {@code notifier.*}.
 *
 * @param mailFrom       sender address of alert e-mails
 * @param webhookTimeout connect AND read timeout for webhook calls. A slow user endpoint must not block
 *                       the listener thread for long: the message is retried later instead.
 */
@ConfigurationProperties(prefix = "notifier")
public record NotifierProperties(String mailFrom, Duration webhookTimeout) {
}
