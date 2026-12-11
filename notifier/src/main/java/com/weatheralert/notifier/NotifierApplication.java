package com.weatheralert.notifier;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * notifier: decides HOW to notify, and does it reliably (architecture.md §3, UC-07).
 *
 * <ul>
 *   <li>Consumes {@code AlertTriggeredMessage}s from {@code notifier.alerts}.</li>
 *   <li>Delivers each alert ONCE through its channel: console, webhook (HTTP POST) or e-mail (SMTP).</li>
 *   <li>Records every delivery (SENT / FAILED, attempts) and answers {@code GET /api/notifications}.</li>
 * </ul>
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class NotifierApplication {

    public static void main(String[] args) {
        SpringApplication.run(NotifierApplication.class, args);
    }
}
