package com.weatheralert.evaluator.messaging;

/**
 * The broker did not confirm an alert. Unchecked, so it rolls back the evaluation transaction and
 * reaches Spring AMQP, which retries the READING (see AlertPublisher).
 */
public class AlertPublishException extends RuntimeException {

    public AlertPublishException(String message) {
        super(message);
    }

    public AlertPublishException(String message, Throwable cause) {
        super(message, cause);
    }
}
