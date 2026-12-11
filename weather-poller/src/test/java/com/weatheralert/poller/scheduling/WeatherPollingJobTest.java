package com.weatheralert.poller.scheduling;

import com.weatheralert.common.messaging.MessageHeaders;
import com.weatheralert.poller.service.PollSummary;
import com.weatheralert.poller.service.PollingService;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WeatherPollingJobTest {

    private final PollingService pollingService = mock(PollingService.class);

    @Test
    void eachCycleRunsWithItsOwnCorrelationIdWhichIsRemovedAfterwards() {
        AtomicReference<String> seenDuringCycle = new AtomicReference<>();
        when(pollingService.pollAll()).thenAnswer(invocation -> {
            seenDuringCycle.set(MDC.get(MessageHeaders.MDC_CORRELATION_ID));
            return new PollSummary(0, 0, 0, 0);
        });

        new WeatherPollingJob(pollingService).run();

        assertThat(seenDuringCycle.get()).isNotBlank();
        assertThat(MDC.get(MessageHeaders.MDC_CORRELATION_ID)).isNull();
    }

    @Test
    void anUnexpectedErrorDoesNotEscapeSoTheScheduleContinues() {
        when(pollingService.pollAll()).thenThrow(new IllegalStateException("database down"));

        assertThatNoException().isThrownBy(() -> new WeatherPollingJob(pollingService).run());
        assertThat(MDC.get(MessageHeaders.MDC_CORRELATION_ID)).isNull();
    }
}
