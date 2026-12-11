package com.weatheralert.poller.config;

import com.weatheralert.common.messaging.MessageHeaders;
import org.slf4j.MDC;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * The three outgoing HTTP clients, one per remote base URL.
 *
 * <p>{@link RestClient.Builder} is provided by Spring Boot, already configured with Boot's JSON converter
 * (its ObjectMapper ignores unknown fields, so new Open-Meteo fields do not break us). It is a PROTOTYPE
 * bean: each parameter below receives its own fresh builder, so the three clients do not share settings.
 *
 * <p><b>Timeouts are essential.</b> Without them, a remote server that accepts the connection but never
 * answers would block the polling thread forever. Connect 2 s, read 5 s (architecture.md §8).
 */
@Configuration
public class HttpClientConfig {

    @Bean
    public RestClient openMeteoForecastClient(RestClient.Builder builder, OpenMeteoProperties props) {
        return builder.baseUrl(props.forecastBaseUrl())
                .requestFactory(withTimeouts(props.connectTimeout(), props.readTimeout()))
                .build();
    }

    @Bean
    public RestClient openMeteoGeocodingClient(RestClient.Builder builder, OpenMeteoProperties props) {
        return builder.baseUrl(props.geocodingBaseUrl())
                .requestFactory(withTimeouts(props.connectTimeout(), props.readTimeout()))
                .build();
    }

    /**
     * Internal call: also forwards the poll cycle's correlation id, so subscription-api's log line for
     * {@code GET /internal/cities} carries the same {@code cid} as ours (NFR-05). Not done for Open-Meteo:
     * our internal ids are none of an external service's business.
     */
    @Bean
    public RestClient subscriptionApiRestClient(RestClient.Builder builder, PollerProperties props) {
        PollerProperties.SubscriptionApi api = props.subscriptionApi();
        return builder.baseUrl(api.baseUrl())
                .requestFactory(withTimeouts(api.connectTimeout(), api.readTimeout()))
                .requestInterceptor(correlationIdForwarder())
                .build();
    }

    /**
     * Copies the MDC correlation id (set by WeatherPollingJob) into the {@code X-Correlation-Id} header.
     * Public so SubscriptionApiClientTest can build its client with exactly this interceptor.
     */
    public static ClientHttpRequestInterceptor correlationIdForwarder() {
        return (request, body, execution) -> {
            String correlationId = MDC.get(MessageHeaders.MDC_CORRELATION_ID);
            if (correlationId != null) {
                request.getHeaders().set(MessageHeaders.HTTP_CORRELATION_ID, correlationId);
            }
            return execution.execute(request, body);
        };
    }

    /** The JDK's built-in HttpURLConnection, with timeouts. Enough for a few calls every 10 minutes. */
    private static SimpleClientHttpRequestFactory withTimeouts(Duration connect, Duration read) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connect);
        factory.setReadTimeout(read);
        return factory;
    }
}
