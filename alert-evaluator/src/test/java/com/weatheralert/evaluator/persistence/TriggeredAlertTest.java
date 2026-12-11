package com.weatheralert.evaluator.persistence;

import com.weatheralert.common.message.AlertTriggeredMessage;
import com.weatheralert.common.message.ChannelType;
import com.weatheralert.common.message.Condition;
import com.weatheralert.common.message.RuleChangeType;
import com.weatheralert.common.message.WeatherReadingMessage;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static com.weatheralert.evaluator.TestData.NOW;
import static com.weatheralert.evaluator.TestData.OBSERVED;
import static com.weatheralert.evaluator.TestData.created;
import static com.weatheralert.evaluator.TestData.reading;
import static com.weatheralert.evaluator.TestData.withChannel;
import static org.assertj.core.api.Assertions.assertThat;

class TriggeredAlertTest {

    @Test
    void messageCarriesRuleReadingAndDeliveryData() {
        UUID ruleId = UUID.randomUUID();
        UUID alertId = UUID.randomUUID();
        RuleReplica rule = RuleReplica.fromEvent(
                withChannel(created(ruleId), RuleChangeType.CREATED, 0, ChannelType.WEBHOOK, "http://hook.test/x"), NOW);
        WeatherReadingMessage reading = reading(32.4);

        AlertTriggeredMessage message = new TriggeredAlert(alertId, rule, reading, 32.4, NOW).toMessage(rule);

        assertThat(message.alertId()).isEqualTo(alertId);
        assertThat(message.ruleId()).isEqualTo(ruleId);
        assertThat(message.userId()).isEqualTo("alice");
        assertThat(message.cityKey()).isEqualTo("berlin");
        assertThat(message.resolvedName()).isEqualTo("Berlin");
        assertThat(message.condition()).isEqualTo(Condition.TEMPERATURE_ABOVE);
        assertThat(message.threshold()).isEqualTo(30.0);
        assertThat(message.actualValue()).isEqualTo(32.4);
        assertThat(message.channel()).isEqualTo(ChannelType.WEBHOOK);
        assertThat(message.channelTarget()).isEqualTo("http://hook.test/x");
        assertThat(message.observedAt()).isEqualTo(OBSERVED);
        assertThat(message.triggeredAt()).isEqualTo(NOW);
        assertThat(message.routingKey()).isEqualTo("alert.webhook.temperature_above");
    }
}
