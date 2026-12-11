package com.weatheralert.poller.adapter.openmeteo;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.weatheralert.poller.domain.WeatherSnapshot;
import com.weatheralert.poller.port.WeatherUnavailableException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;

import java.time.Instant;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static com.weatheralert.poller.Fixtures.BERLIN;
import static com.weatheralert.poller.Fixtures.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The adapter against a fake Open-Meteo: WireMock is a real HTTP server on a random port inside this JVM.
 * So this test covers the real request (path, query parameters), real JSON parsing and real HTTP errors,
 * without Internet access and without Docker.
 */
class OpenMeteoWeatherAdapterTest {

    @RegisterExtension
    static WireMockExtension openMeteo = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private OpenMeteoWeatherAdapter adapter() {
        return new OpenMeteoWeatherAdapter(RestClient.builder().baseUrl(openMeteo.baseUrl()).build());
    }

    @Test
    void mapsARealOpenMeteoAnswerToOurSnapshot() {
        openMeteo.stubFor(get(urlPathEqualTo("/v1/forecast")).willReturn(okJson(json("forecast-berlin.json"))));

        WeatherSnapshot snapshot = adapter().currentWeather(BERLIN);

        assertThat(snapshot.temperatureC()).isEqualTo(3.1);
        assertThat(snapshot.humidityPct()).isEqualTo(90);
        assertThat(snapshot.precipitationMm()).isEqualTo(0.1);
        assertThat(snapshot.windSpeedKmh()).isEqualTo(11.0);
        assertThat(snapshot.observedAt()).isEqualTo(Instant.parse("2026-12-11T16:00:00Z"));
    }

    @Test
    void sendsCoordinatesFieldsAndUtc() {
        openMeteo.stubFor(get(urlPathEqualTo("/v1/forecast")).willReturn(okJson(json("forecast-berlin.json"))));

        adapter().currentWeather(BERLIN);

        openMeteo.verify(getRequestedFor(urlPathEqualTo("/v1/forecast"))
                .withQueryParam("latitude", equalTo("52.52437"))
                .withQueryParam("longitude", equalTo("13.41053"))
                .withQueryParam("current", equalTo(OpenMeteoWeatherAdapter.CURRENT_FIELDS))
                .withQueryParam("timezone", equalTo("UTC")));
    }

    @Test
    void serverErrorIsThrownAsIsSoTheDecoratorCanRetryIt() {
        openMeteo.stubFor(get(urlPathEqualTo("/v1/forecast")).willReturn(aResponse().withStatus(503)));

        assertThatThrownBy(() -> adapter().currentWeather(BERLIN)).isInstanceOf(HttpServerErrorException.class);
    }

    @Test
    void rateLimitIsThrownAsTooManyRequests() {
        openMeteo.stubFor(get(urlPathEqualTo("/v1/forecast")).willReturn(aResponse().withStatus(429)));

        assertThatThrownBy(() -> adapter().currentWeather(BERLIN)).isInstanceOf(HttpClientErrorException.TooManyRequests.class);
    }

    @Test
    void answerWithoutCurrentBlockIsUnavailable() {
        openMeteo.stubFor(get(urlPathEqualTo("/v1/forecast")).willReturn(okJson("{\"latitude\":52.5,\"longitude\":13.4}")));

        assertThatThrownBy(() -> adapter().currentWeather(BERLIN)).isInstanceOf(WeatherUnavailableException.class);
    }

    @Test
    void missingValueIsUnavailableInsteadOfZero() {
        openMeteo.stubFor(get(urlPathEqualTo("/v1/forecast")).willReturn(okJson("""
                {"current":{"time":"2026-12-11T16:00","temperature_2m":3.1,"relative_humidity_2m":90,"precipitation":0.1}}
                """)));   // wind_speed_10m missing

        assertThatThrownBy(() -> adapter().currentWeather(BERLIN))
                .isInstanceOf(WeatherUnavailableException.class)
                .hasMessageContaining("incomplete");
    }
}
