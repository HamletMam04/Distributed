package com.weatheralert.notifier.channel;

import com.weatheralert.common.message.AlertTriggeredMessage;
import com.weatheralert.common.message.ChannelType;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.URI;

/**
 * HTTP POST of the alert as JSON to the user's URL. Body:
 * <pre>
 * {"subject":"Weather alert: Berlin", "body":"Berlin: temperature 32.4 °C is above ...",
 *  "alert":{"alertId":"c3e0…","ruleId":"41b7…", ... the full AlertTriggeredMessage ...}}
 * </pre>
 * Any non-2xx answer, timeout or connection error → {@link NotificationDeliveryException}.
 * The receiver can de-duplicate by {@code alert.alertId} if it wants to be extra safe.
 */
public class WebhookNotificationChannel implements NotificationChannel {

    /** JSON shape of the POST body. A record → Jackson writes exactly these three fields. */
    record WebhookPayload(String subject, String body, AlertTriggeredMessage alert) {
    }

    private final RestClient restClient;
    private final URI target;

    public WebhookNotificationChannel(RestClient restClient, URI target) {
        this.restClient = restClient;
        this.target = target;
    }

    @Override
    public ChannelType type() {
        return ChannelType.WEBHOOK;
    }

    @Override
    public void send(NotificationContent content) {
        try {
            restClient.post()
                    .uri(target)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new WebhookPayload(content.subject(), content.body(), content.alert()))
                    .retrieve()            // throws for 4xx/5xx
                    .toBodilessEntity();   // we do not care what the receiver answers, only that it is 2xx
        } catch (RestClientException e) {
            throw new NotificationDeliveryException("Webhook " + target + " failed: " + e.getMessage(), e);
        }
    }

    URI target() {
        return target;
    }
}
