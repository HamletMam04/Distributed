package com.weatheralert.notifier.channel;

import com.weatheralert.common.message.AlertTriggeredMessage;

/**
 * What to say, independent of HOW it is sent. Built once by NotificationMessageFormatter, used by every
 * channel: console logs {@code subject + body}, e-mail uses them as subject and text, webhook sends them
 * together with the raw alert (so a program receiving it can read the numbers without parsing the text).
 */
public record NotificationContent(String subject, String body, AlertTriggeredMessage alert) {
}
