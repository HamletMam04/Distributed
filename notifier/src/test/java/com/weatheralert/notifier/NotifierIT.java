package com.weatheralert.notifier;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.weatheralert.common.message.AlertTriggeredMessage;
import com.weatheralert.common.message.ChannelType;
import com.weatheralert.common.messaging.MessagingNames;
import com.weatheralert.notifier.persistence.Notification;
import com.weatheralert.notifier.persistence.NotificationRepository;
import com.weatheralert.notifier.persistence.NotificationStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.ok;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static com.weatheralert.notifier.TestAlerts.alert;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * The notifier against a real PostgreSQL and RabbitMQ (Testcontainers). The test plays alert-evaluator (it
 * publishes alerts to {@code weather.alerts}) and the user's webhook endpoint (WireMock).
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
class NotifierIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    @ServiceConnection
    static RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:4-management");

    @RegisterExtension
    static WireMockExtension webhook = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @Autowired
    private RabbitTemplate rabbitTemplate;
    @Autowired
    private NotificationRepository notifications;

    private void publish(AlertTriggeredMessage alert) {
        rabbitTemplate.convertAndSend(MessagingNames.ALERTS_EXCHANGE, alert.routingKey(), alert);
    }

    @Test
    void webhookAlertIsDeliveredOnceEvenIfPublishedTwice() {
        webhook.stubFor(post(urlEqualTo("/ok")).willReturn(ok()));
        AlertTriggeredMessage alert = alert(ChannelType.WEBHOOK, webhook.baseUrl() + "/ok");

        publish(alert);
        await().atMost(Duration.ofSeconds(10)).until(() -> notifications.existsByAlertIdAndStatus(
                alert.alertId(), NotificationStatus.SENT));

        publish(alert);   // duplicate, e.g. the evaluator retried after publishing
        // Give the duplicate time to be consumed, then check it did NOT cause a second POST.
        await().pollDelay(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                webhook.verify(1, postRequestedFor(urlEqualTo("/ok"))
                        .withRequestBody(matchingJsonPath("$.alert.alertId", com.github.tomakehurst.wiremock.client.WireMock.equalTo(alert.alertId().toString())))));

        Notification row = notifications.findByAlertId(alert.alertId()).orElseThrow();
        assertThat(row.getAttempts()).isEqualTo(1);
    }

    @Test
    void failingWebhookIsRetriedRecordedAndDeadLettered() {
        webhook.stubFor(post(urlEqualTo("/broken")).willReturn(aResponse().withStatus(503)));
        AlertTriggeredMessage alert = alert(ChannelType.WEBHOOK, webhook.baseUrl() + "/broken");

        publish(alert);

        // 3 attempts (waits 1 s + 2 s), then rejected → weather.dlx → notifier.alerts.dlq
        Message dead = rabbitTemplate.receive(MessagingNames.dlq(MessagingNames.NOTIFIER_ALERTS_QUEUE), 15_000);
        assertThat(dead).as("the alert in the DLQ").isNotNull();
        webhook.verify(3, postRequestedFor(urlEqualTo("/broken")));
        Notification row = notifications.findByAlertId(alert.alertId()).orElseThrow();
        assertThat(row.getStatus()).isEqualTo(NotificationStatus.FAILED);
        assertThat(row.getAttempts()).isEqualTo(3);
        assertThat(row.getLastError()).contains("503");
    }

    @Test
    void consoleAlertNeedsNoTarget() {
        AlertTriggeredMessage alert = alert(ChannelType.CONSOLE, null);

        publish(alert);

        await().atMost(Duration.ofSeconds(10)).until(() -> notifications.existsByAlertIdAndStatus(
                alert.alertId(), NotificationStatus.SENT));
    }
}
