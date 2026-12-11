package com.weatheralert.notifier.channel;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.weatheralert.common.message.AlertTriggeredMessage;
import com.weatheralert.common.message.ChannelType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.time.Duration;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.ok;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static com.weatheralert.notifier.TestAlerts.alert;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Against a real HTTP server (WireMock) in this JVM: the request body, status handling and timeout. */
class WebhookNotificationChannelTest {

    @RegisterExtension
    static WireMockExtension receiver = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    /**
     * The application gets Spring Boot's RestClient.Builder, whose JSON converter writes dates as ISO strings
     * ("2026-07-14T13:00:00Z"). A bare RestClient.builder() would write them as numbers (1784034000.0).
     * This test configures the same behaviour as Boot, so it checks the JSON production really sends.
     */
    private WebhookNotificationChannel channel(Duration timeout) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setReadTimeout(timeout);
        ObjectMapper bootLikeMapper = Jackson2ObjectMapperBuilder.json()
                .featuresToDisable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .build();
        RestClient client = RestClient.builder()
                .requestFactory(factory)
                .messageConverters(converters -> converters.addFirst(new MappingJackson2HttpMessageConverter(bootLikeMapper)))
                .build();
        return new WebhookNotificationChannel(client, URI.create(receiver.baseUrl() + "/hook"));
    }

    private static NotificationContent content(AlertTriggeredMessage alert) {
        return new NotificationContent("Weather alert: Berlin", "Berlin: temperature 32.4 °C ...", alert);
    }

    @Test
    void postsSubjectBodyAndTheFullAlertAsJson() {
        receiver.stubFor(post(urlEqualTo("/hook")).willReturn(ok()));
        AlertTriggeredMessage alert = alert(ChannelType.WEBHOOK, receiver.baseUrl() + "/hook");

        channel(Duration.ofSeconds(3)).send(content(alert));

        receiver.verify(postRequestedFor(urlEqualTo("/hook"))
                .withHeader("Content-Type", equalTo("application/json"))
                .withRequestBody(equalToJson("""
                        {"subject":"Weather alert: Berlin",
                         "body":"Berlin: temperature 32.4 °C ...",
                         "alert":{"alertId":"%s","condition":"TEMPERATURE_ABOVE","actualValue":32.4,
                                  "observedAt":"2026-07-14T13:00:00Z"}}
                        """.formatted(alert.alertId()), true, true)));   // ignore array order, ignore extra fields
    }

    @Test
    void serverErrorIsADeliveryFailure() {
        receiver.stubFor(post(urlEqualTo("/hook")).willReturn(aResponse().withStatus(500)));

        assertThatThrownBy(() -> channel(Duration.ofSeconds(3)).send(content(alert(ChannelType.WEBHOOK, "x"))))
                .isInstanceOf(NotificationDeliveryException.class)
                .hasMessageContaining("500");
    }

    @Test
    void slowReceiverTimesOut() {
        receiver.stubFor(post(urlEqualTo("/hook")).willReturn(ok().withFixedDelay(1_000)));

        assertThatThrownBy(() -> channel(Duration.ofMillis(200)).send(content(alert(ChannelType.WEBHOOK, "x"))))
                .isInstanceOf(NotificationDeliveryException.class);
    }
}
