package com.weatheralert.poller.scheduling;

import com.weatheralert.common.messaging.MessageHeaders;
import com.weatheralert.poller.service.PollSummary;
import com.weatheralert.poller.service.PollingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * The trigger of UC-05. Kept separate from PollingService so the polling logic can be called (and tested)
 * without waiting for a timer.
 *
 * <p>{@code fixedDelay}: the next cycle starts {@code poller.interval} AFTER the previous one ENDED. So two
 * cycles can never overlap, even if one is slow. ({@code fixedRate} would start them on a fixed clock.)
 * {@code initialDelay}: gives the other services a moment after start-up.
 *
 * <p>Each cycle gets its own correlation id (architecture.md §9): every log line of the cycle, the
 * {@code GET /internal/cities} call and every published reading carry it.
 */
@Component
public class WeatherPollingJob {

    private static final Logger log = LoggerFactory.getLogger(WeatherPollingJob.class);

    private final PollingService pollingService;

    public WeatherPollingJob(PollingService pollingService) {
        this.pollingService = pollingService;
    }

    @Scheduled(fixedDelayString = "${poller.interval}", initialDelayString = "${poller.initial-delay}")
    public void run() {
        MDC.put(MessageHeaders.MDC_CORRELATION_ID, UUID.randomUUID().toString());
        long start = System.nanoTime();
        try {
            PollSummary summary = pollingService.pollAll();
            log.info("Poll cycle done in {} ms: {} cities, {} polled, {} skipped, {} failed",
                    (System.nanoTime() - start) / 1_000_000,
                    summary.cities(), summary.polled(), summary.skipped(), summary.failed());
        } catch (RuntimeException e) {
            // E.g. the poller's own database is down. Log and keep the schedule alive; the next cycle tries again.
            log.error("Poll cycle failed", e);
        } finally {
            MDC.remove(MessageHeaders.MDC_CORRELATION_ID);
        }
    }
}
