package com.weatheralert.common.messaging;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Verifies the template's fixed order of steps and its guarantees (MDC cleanup, exception propagation). */
class AbstractMessageConsumerTest {

    /** A test subclass that records what the template called, and what the MDC contained at that time. */
    static class RecordingConsumer extends AbstractMessageConsumer<String> {
        final List<String> calls = new ArrayList<>();
        boolean duplicate;
        RuntimeException failure;
        String correlationIdSeenInProcess;

        @Override
        protected String messageId(String payload) {
            calls.add("messageId");
            return payload;
        }

        @Override
        protected boolean alreadyProcessed(String payload) {
            calls.add("alreadyProcessed");
            return duplicate;
        }

        @Override
        protected void process(String payload) {
            calls.add("process");
            correlationIdSeenInProcess = MDC.get(MessageHeaders.MDC_CORRELATION_ID);
            if (failure != null) {
                throw failure;
            }
        }

        @Override
        protected void onProcessed(String payload) {
            calls.add("onProcessed");
        }
    }

    private final RecordingConsumer consumer = new RecordingConsumer();

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void runsStepsInFixedOrder() {
        consumer.consume("msg-1", "cid-1");

        assertThat(consumer.calls).containsExactly("messageId", "alreadyProcessed", "process", "onProcessed");
    }

    @Test
    void skipsProcessingWhenAlreadyProcessed() {
        consumer.duplicate = true;

        consumer.consume("msg-1", "cid-1");

        assertThat(consumer.calls).containsExactly("messageId", "alreadyProcessed");
    }

    @Test
    void exposesCorrelationIdInMdcDuringProcessingAndRemovesItAfterwards() {
        consumer.consume("msg-1", "cid-1");

        assertThat(consumer.correlationIdSeenInProcess).isEqualTo("cid-1");
        assertThat(MDC.get(MessageHeaders.MDC_CORRELATION_ID)).isNull();
    }

    @Test
    void generatesCorrelationIdWhenMissing() {
        consumer.consume("msg-1", null);

        assertThat(consumer.correlationIdSeenInProcess).isNotBlank();
    }

    @Test
    void propagatesExceptionsSoTheBrokerCanRetryAndStillCleansMdc() {
        consumer.failure = new IllegalStateException("boom");

        assertThatThrownBy(() -> consumer.consume("msg-1", "cid-1"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("boom");
        assertThat(consumer.calls).doesNotContain("onProcessed");
        assertThat(MDC.get(MessageHeaders.MDC_CORRELATION_ID)).isNull();
    }
}
