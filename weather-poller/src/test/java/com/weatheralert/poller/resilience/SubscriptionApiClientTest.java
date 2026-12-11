package com.weatheralert.poller.resilience;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.weatheralert.common.messaging.MessageHeaders;
import com.weatheralert.poller.config.HttpClientConfig;
import com.weatheralert.poller.service.TrackedCityService;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.slf4j.MDC;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** subscription-api is played by WireMock; TrackedCityService (the database side) is a Mockito mock. */
class SubscriptionApiClientTest {

    @RegisterExtension
    static WireMockExtension subscriptionApi = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private final TrackedCityService trackedCities = mock(TrackedCityService.class);

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    private SubscriptionApiClient client() {
        RestClient restClient = RestClient.builder()
                .baseUrl(subscriptionApi.baseUrl())
                .requestInterceptor(HttpClientConfig.correlationIdForwarder())   // the application's own interceptor
                .build();
        Retry fastRetry = Retry.of("test", RetryConfig.from(ResilienceConfig.retryConfig()).waitDuration(Duration.ofMillis(1)).build());
        return new SubscriptionApiClient(restClient, CircuitBreaker.of("test", ResilienceConfig.circuitBreakerConfig()),
                fastRetry, trackedCities);
    }

    @Test
    void successRecordsTheCitiesAndForwardsTheCorrelationId() {
        subscriptionApi.stubFor(get(urlEqualTo("/internal/cities")).willReturn(okJson("[\"berlin\",\"new york\"]")));
        when(trackedCities.recordActive(List.of("berlin", "new york"))).thenReturn(List.of("berlin", "new york"));
        MDC.put(MessageHeaders.MDC_CORRELATION_ID, "cycle-7");

        assertThat(client().activeCityKeys()).containsExactly("berlin", "new york");

        subscriptionApi.verify(getRequestedFor(urlEqualTo("/internal/cities"))
                .withHeader(MessageHeaders.HTTP_CORRELATION_ID, equalTo("cycle-7")));
        verify(trackedCities, never()).recentlyActive();
    }

    @Test
    void unavailableServiceIsRetriedThenTheLastKnownListIsUsed() {
        subscriptionApi.stubFor(get(urlEqualTo("/internal/cities")).willReturn(aResponse().withStatus(503)));
        when(trackedCities.recentlyActive()).thenReturn(List.of("berlin"));

        assertThat(client().activeCityKeys()).containsExactly("berlin");

        subscriptionApi.verify(3, getRequestedFor(urlEqualTo("/internal/cities")));
        verify(trackedCities, never()).recordActive(any());
    }

    @Test
    void unreachableServiceAlsoFallsBack() {
        when(trackedCities.recentlyActive()).thenReturn(List.of("yerevan"));
        RestClient nowhere = RestClient.builder().baseUrl("http://localhost:1").build();   // nothing listens on port 1
        Retry fastRetry = Retry.of("t", RetryConfig.from(ResilienceConfig.retryConfig()).waitDuration(Duration.ofMillis(1)).build());
        SubscriptionApiClient client = new SubscriptionApiClient(nowhere,
                CircuitBreaker.of("t", ResilienceConfig.circuitBreakerConfig()), fastRetry, trackedCities);

        assertThat(client.activeCityKeys()).containsExactly("yerevan");
    }
}
