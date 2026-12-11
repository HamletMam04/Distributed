package com.weatheralert.notifier.service;

import com.weatheralert.common.message.ChannelType;
import com.weatheralert.common.message.Condition;
import com.weatheralert.notifier.channel.NotificationContent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static com.weatheralert.notifier.TestAlerts.alert;
import static org.assertj.core.api.Assertions.assertThat;

class NotificationMessageFormatterTest {

    private final NotificationMessageFormatter formatter = new NotificationMessageFormatter();

    @Test
    void temperatureAboveReadsNaturally() {
        NotificationContent content = formatter.format(alert(ChannelType.CONSOLE, null));

        assertThat(content.subject()).isEqualTo("Weather alert: Berlin, temperature above 30.0 °C");
        assertThat(content.body()).isEqualTo(
                "Berlin: temperature 32.4 °C is above your threshold of 30.0 °C (observed 2026-07-14 13:00 UTC).");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "TEMPERATURE_BELOW   | -5  | -7.25 | Berlin: temperature -7.3 °C is below your threshold of -5.0 °C",
            "WIND_SPEED_ABOVE    | 50  | 61    | Berlin: wind speed 61.0 km/h is above your threshold of 50.0 km/h",
            "PRECIPITATION_ABOVE | 2   | 3.5   | Berlin: precipitation 3.5 mm is above your threshold of 2.0 mm",
            "HUMIDITY_ABOVE      | 90  | 95    | Berlin: humidity 95.0 % is above your threshold of 90.0 %"
    })
    void everyConditionHasItsOwnWordingAndUnit(Condition condition, double threshold, double actual, String expectedStart) {
        NotificationContent content = formatter.format(alert(condition, threshold, actual, ChannelType.CONSOLE, null));

        assertThat(content.body()).startsWith(expectedStart);
    }

    @Test
    void contentKeepsTheAlertForTheWebhook() {
        var alert = alert(ChannelType.WEBHOOK, "http://hook.test");

        assertThat(formatter.format(alert).alert()).isSameAs(alert);
    }
}
