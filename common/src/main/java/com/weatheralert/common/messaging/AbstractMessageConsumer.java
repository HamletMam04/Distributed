package com.weatheralert.common.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import java.util.UUID;

/**
 * TEMPLATE METHOD pattern (design-patterns.md §2.8).
 *
 * <p>{@link #consume} is the template: it fixes the ORDER of the steps every consumer needs, and is
 * {@code final} so no subclass can change that order. Subclasses fill in only what differs:
 * <ul>
 *   <li>{@link #messageId} (abstract): which field identifies the message in logs</li>
 *   <li>{@link #process} (abstract): the real work</li>
 *   <li>{@link #alreadyProcessed} (hook, default {@code false}): duplicate detection</li>
 *   <li>{@link #onProcessed} (hook, default no-op): optional after-work</li>
 * </ul>
 *
 * <p>Exceptions are deliberately NOT caught. They must reach Spring AMQP, which retries and finally
 * dead-letters the message (architecture.md §6.5). The {@code finally} block still cleans up the MDC.
 *
 * <p>Typical subclass (in a service, where the queue configuration lives):
 * <pre>{@code
 * @RabbitListener(queues = MessagingNames.NOTIFIER_ALERTS_QUEUE)
 * public void onMessage(AlertTriggeredMessage msg,
 *                       @Header(name = MessageHeaders.AMQP_CORRELATION_ID, required = false) String cid) {
 *     consume(msg, cid);
 * }
 * }</pre>
 *
 * @param <T> the message type, e.g. {@code WeatherReadingMessage}
 */
public abstract class AbstractMessageConsumer<T> {

    /** {@code getClass()} is the concrete subclass, so log lines show e.g. "AlertConsumer". */
    protected final Logger log = LoggerFactory.getLogger(getClass());

    public final void consume(T payload, String correlationId) {
        // A message without a correlation id (e.g. sent by hand from the RabbitMQ UI) still gets one,
        // so its log lines can be grouped.
        String cid = (correlationId == null || correlationId.isBlank())
                ? UUID.randomUUID().toString()
                : correlationId;
        MDC.put(MessageHeaders.MDC_CORRELATION_ID, cid);
        long startNanos = System.nanoTime();
        String id = messageId(payload);
        try {
            if (alreadyProcessed(payload)) {
                log.info("Skipping duplicate message {}", id);
                return;
            }
            process(payload);
            onProcessed(payload);
            log.info("Processed message {} in {} ms", id, (System.nanoTime() - startNanos) / 1_000_000);
        } finally {
            // Listener threads are pooled and reused. Without this, the next message on this thread
            // would log the previous message's correlation id.
            MDC.remove(MessageHeaders.MDC_CORRELATION_ID);
        }
    }

    /** Identifier of the message for log lines, e.g. the event id. */
    protected abstract String messageId(T payload);

    /** The consumer's actual work. Throw to trigger retry / dead-lettering. */
    protected abstract void process(T payload);

    /** Hook: return {@code true} to skip a message that was already handled (idempotent consumer). */
    protected boolean alreadyProcessed(T payload) {
        return false;
    }

    /** Hook: runs only after {@link #process} succeeded. */
    protected void onProcessed(T payload) {
    }
}
