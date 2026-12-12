package com.weatheralert.poller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.weatheralert.common.message.WeatherReadingMessage;
import com.weatheralert.common.messaging.MessageHeaders;
import com.weatheralert.common.messaging.MessagingNames;
import com.weatheralert.poller.persistence.TrackedCityRepository;
import com.weatheralert.poller.persistence.WeatherReadingRepository;
import com.weatheralert.poller.scheduling.WeatherPollingJob;
import com.weatheralert.poller.service.PollSummary;
import com.weatheralert.poller.service.PollingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static com.weatheralert.poller.Fixtures.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The whole poller wired for real: Postgres + RabbitMQ in containers, and ONE WireMock server playing both
 * Open-Meteo (/v1/search, /v1/forecast) and subscription-api (/internal/cities).
 *
 * <p>The scheduler is pushed one hour into the future ({@code poller.initial-delay}); each test starts a
 * cycle itself by calling the job, so nothing runs at an unpredictable moment.
 */
@SpringBootTest(properties = "poller.initial-delay=PT1H")
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class WeatherPollerIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    @ServiceConnection
    static RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:4-management");

    @RegisterExtension
    static WireMockExtension remote = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    /** Point all three base URLs at WireMock. Evaluated when the Spring context starts. */
    @DynamicPropertySource
    static void remoteUrls(DynamicPropertyRegistry registry) {
        registry.add("openmeteo.forecast-base-url", remote::baseUrl);
        registry.add("openmeteo.geocoding-base-url", remote::baseUrl);
        registry.add("poller.subscription-api.base-url", remote::baseUrl);
    }

    @TestConfiguration
    static class TestEvaluatorQueue {
        /**
         * Exclusive, but NOT auto-delete. ({@code AnonymousQueue} is auto-delete: RabbitMQ deletes it as soon as
         * its last consumer leaves, and every {@code rabbitTemplate.receive(queue, timeout)} is a consumer that
         * leaves. The first receive deleted the queue, so later tests found "no queue", 404.)
         * Exclusive = belongs to this test's connection; RabbitMQ deletes it when that connection closes.
         */
        @Bean
        Queue testReadingsQueue() {
            return new Queue("test.readings." + UUID.randomUUID(), false, true, false); // durable, exclusive, autoDelete
        }

        @Bean
        Binding testReadingsBinding(Queue testReadingsQueue, TopicExchange readingsExchange) {
            return BindingBuilder.bind(testReadingsQueue).to(readingsExchange).with(MessagingNames.ALL_READINGS);
        }
    }

    @Autowired
    private WeatherPollingJob job;
    @Autowired
    private PollingService pollingService;
    @Autowired
    private RabbitTemplate rabbitTemplate;
    @Autowired
    private Queue testReadingsQueue;
    @Autowired
    private TrackedCityRepository trackedCities;
    @Autowired
    private WeatherReadingRepository readings;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private MockMvc mvc;

    @BeforeEach
    void openMeteoKnowsBerlin() {
        remote.stubFor(get(urlPathEqualTo("/v1/search")).willReturn(okJson(json("geocoding-berlin.json"))));
        remote.stubFor(get(urlPathEqualTo("/v1/forecast")).willReturn(okJson(json("forecast-berlin.json"))));
    }

    @Test
    void cycleGeocodesPollsStoresAndPublishes() throws Exception {
        remote.stubFor(get(urlEqualTo("/internal/cities")).willReturn(okJson("[\"berlin\"]")));

        job.run();

        Message message = rabbitTemplate.receive(testReadingsQueue.getName(), 5_000);
        assertThat(message).as("a reading within 5 s").isNotNull();
        assertThat(message.getMessageProperties().getReceivedRoutingKey()).isEqualTo("reading.berlin");
        String cycleId = message.getMessageProperties().getHeader(MessageHeaders.AMQP_CORRELATION_ID);
        assertThat(cycleId).isNotBlank();
        WeatherReadingMessage reading = objectMapper.readValue(message.getBody(), WeatherReadingMessage.class);
        assertThat(reading.temperatureC()).isEqualTo(3.1);
        assertThat(readings.findById(reading.messageId())).isPresent();          // stored with the same id
        assertThat(trackedCities.findById("berlin").orElseThrow().isGeocoded()).isTrue();
        // The same cycle id went to subscription-api over HTTP and to RabbitMQ.
        remote.verify(getRequestedFor(urlEqualTo("/internal/cities"))
                .withHeader(MessageHeaders.HTTP_CORRELATION_ID, equalTo(cycleId)));

        // MockMvcRequestBuilders.get written out: "get" alone is WireMock's get (static import above).
        mvc.perform(MockMvcRequestBuilders.get("/api/readings/latest").param("city", "Berlin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messageId").value(reading.messageId().toString()));

        // Second cycle: coordinates come from the cache, geocoding is not called again.
        job.run();
        assertThat(rabbitTemplate.receive(testReadingsQueue.getName(), 5_000)).isNotNull();
        remote.verify(1, getRequestedFor(urlPathEqualTo("/v1/search")));
    }

    @Test
    void subscriptionApiDownFallsBackToTheLastKnownCities() {
        remote.stubFor(get(urlEqualTo("/internal/cities")).willReturn(okJson("[\"berlin\"]")));
        pollingService.pollAll();                       // berlin is now "seen active"
        rabbitTemplate.receive(testReadingsQueue.getName(), 5_000);

        remote.stubFor(get(urlEqualTo("/internal/cities")).willReturn(aResponse().withStatus(503)));
        PollSummary summary = pollingService.pollAll();

        assertThat(summary.polled()).isEqualTo(1);       // polled from the fallback list
        assertThat(rabbitTemplate.receive(testReadingsQueue.getName(), 5_000)).isNotNull();
    }
}
