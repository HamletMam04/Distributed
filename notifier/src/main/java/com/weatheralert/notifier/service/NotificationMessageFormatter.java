package com.weatheralert.notifier.service;

import com.weatheralert.common.message.AlertTriggeredMessage;
import com.weatheralert.notifier.channel.NotificationContent;
import org.springframework.stereotype.Component;

import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Turns an alert into human text, once, for every channel. Example:
 * <pre>
 * subject: Weather alert: Berlin, temperature above 30.0 °C
 * body:    Berlin: temperature 32.4 °C is above your threshold of 30.0 °C (observed 2026-07-14 13:00 UTC).
 * </pre>
 * The wording per condition lives here (presentation), not in the Condition enum in common (contract) and
 * not in alert-evaluator's strategies (decision logic).
 */
@Component
public class NotificationMessageFormatter {

    private static final DateTimeFormatter OBSERVED =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'").withZone(ZoneOffset.UTC);

    public NotificationContent format(AlertTriggeredMessage alert) {
        String place = alert.resolvedName() != null ? alert.resolvedName() : alert.cityKey();
        String unit = alert.condition().unit();
        String measure = switch (alert.condition()) {        // must cover every Condition, or no compile
            case TEMPERATURE_ABOVE, TEMPERATURE_BELOW -> "temperature";
            case WIND_SPEED_ABOVE -> "wind speed";
            case PRECIPITATION_ABOVE -> "precipitation";
            case HUMIDITY_ABOVE -> "humidity";
        };
        String direction = switch (alert.condition()) {
            case TEMPERATURE_BELOW -> "below";
            case TEMPERATURE_ABOVE, WIND_SPEED_ABOVE, PRECIPITATION_ABOVE, HUMIDITY_ABOVE -> "above";
        };

        String subject = "Weather alert: %s, %s %s %s %s".formatted(
                place, measure, direction, number(alert.threshold()), unit);
        String body = "%s: %s %s %s is %s your threshold of %s %s (observed %s).".formatted(
                place, measure, number(alert.actualValue()), unit, direction,
                number(alert.threshold()), unit, OBSERVED.format(alert.observedAt()));
        return new NotificationContent(subject, body, alert);
    }

    /** One decimal, always with a dot: Locale.ROOT, so a German server does not write "32,4". */
    private static String number(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }
}
