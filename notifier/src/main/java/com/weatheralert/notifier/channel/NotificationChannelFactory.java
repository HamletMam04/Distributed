package com.weatheralert.notifier.channel;

import com.weatheralert.common.message.ChannelType;
import com.weatheralert.notifier.config.NotifierProperties;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.URI;

/**
 * FACTORY pattern (design-patterns.md §2.6): creates the right {@link NotificationChannel} for an alert.
 *
 * <p>Why a factory: the channel type AND its target (URL, address) are known only at runtime, from the
 * message. Each channel needs different collaborators (a RestClient, a JavaMailSender, nothing). The
 * factory is the one place that knows those construction details; NotificationService only says
 * "give me a channel for WEBHOOK, https://…" and calls {@code send}.
 *
 * <p>Factory vs Strategy (alert-evaluator): strategies are stateless singletons that are SELECTED.
 * Channels hold per-alert state (the target) and must be CREATED.
 *
 * <p>The shared, expensive parts are built ONCE here (the RestClient with its timeouts) and handed to
 * every channel; only the cheap channel object is new per alert.
 */
@Component
public class NotificationChannelFactory {

    private final RestClient webhookClient;
    private final JavaMailSender mailSender;
    private final NotifierProperties properties;

    public NotificationChannelFactory(RestClient.Builder restClientBuilder, JavaMailSender mailSender,
                                      NotifierProperties properties) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(properties.webhookTimeout());
        requestFactory.setReadTimeout(properties.webhookTimeout());
        this.webhookClient = restClientBuilder.requestFactory(requestFactory).build();
        this.mailSender = mailSender;
        this.properties = properties;
    }

    /**
     * A {@code switch} EXPRESSION over the enum: it must cover every constant or the code does not compile.
     * A new ChannelType (say SMS) therefore cannot be forgotten here.
     *
     * @throws IllegalArgumentException if the target is missing or unusable. subscription-api validates
     *         targets, so this only happens for a hand-made or corrupted message.
     */
    public NotificationChannel create(ChannelType type, String target) {
        return switch (type) {
            case CONSOLE -> new ConsoleNotificationChannel();
            case WEBHOOK -> new WebhookNotificationChannel(webhookClient, webhookUri(target));
            case EMAIL -> new EmailNotificationChannel(mailSender, properties.mailFrom(), requireTarget(type, target));
        };
    }

    private static URI webhookUri(String target) {
        URI uri = URI.create(requireTarget(ChannelType.WEBHOOK, target));   // throws IllegalArgumentException if malformed
        if (!uri.isAbsolute() || uri.getHost() == null
                || !("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))) {
            throw new IllegalArgumentException("Webhook target must be an absolute http(s) URL: " + target);
        }
        return uri;
    }

    private static String requireTarget(ChannelType type, String target) {
        if (target == null || target.isBlank()) {
            throw new IllegalArgumentException(type + " channel needs a target");
        }
        return target.trim();
    }
}
