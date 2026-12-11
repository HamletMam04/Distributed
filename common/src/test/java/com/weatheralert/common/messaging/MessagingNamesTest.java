package com.weatheralert.common.messaging;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MessagingNamesTest {

    @ParameterizedTest
    @CsvSource({
            "berlin,         reading.berlin",
            "Berlin,         reading.berlin",
            "new york,       reading.new-york",
            "st. louis,      reading.st-louis",
            "'  yerevan  ',  reading.yerevan",
    })
    void readingKeyIsASingleSafeWordAfterThePrefix(String cityKey, String expected) {
        assertThat(MessagingNames.readingKey(cityKey)).isEqualTo(expected);
    }

    @Test
    void dlqAppendsSuffix() {
        assertThat(MessagingNames.dlq(MessagingNames.NOTIFIER_ALERTS_QUEUE)).isEqualTo("notifier.alerts.dlq");
    }
}
