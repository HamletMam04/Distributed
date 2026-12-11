package com.weatheralert.acceptance.support;

import com.github.tomakehurst.wiremock.client.WireMock;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToIgnoreCase;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;

/**
 * Open-Meteo, played by the WireMock container. Real weather cannot be arranged ("make it 32 °C in Berlin"),
 * a stub can (architecture.md §11).
 *
 * <p>The JSON has the same shape as Open-Meteo's real answers (see weather-poller's recorded fixtures in
 * src/test/resources/openmeteo), reduced to the fields the poller reads.
 *
 * <p>WireMock rule used here: when several stubs match a request, the one added LAST wins. So "reports
 * 32.4" simply adds a newer forecast stub on top of the default one.
 */
public class FakeOpenMeteo {

    private static final String FORECAST_PATH = "/v1/forecast";
    private static final String GEOCODING_PATH = "/v1/search";

    private final WireMock wireMock;

    public FakeOpenMeteo(WireMock wireMock) {
        this.wireMock = wireMock;
    }

    /** Geocoding answers for {@code city} with the given coordinates (the poller asks once, then caches). */
    public void knowsCity(String city, double latitude, double longitude) {
        String json = """
                {"results":[{"id":1,"name":"%s","latitude":%s,"longitude":%s,"country_code":"DE","country":"Germany"}],
                 "generationtime_ms":0.1}
                """.formatted(city, number(latitude), number(longitude));
        wireMock.register(get(urlPathEqualTo(GEOCODING_PATH))
                // The poller sends the normalized city key ("berlin"), so compare without case.
                .withQueryParam("name", equalToIgnoreCase(city))
                .willReturn(okJson(json)));
    }

    /** Every forecast request (any coordinates) now returns this temperature, observed "now". */
    public void reportsTemperature(double celsius) {
        // Open-Meteo's "time" is a local time without zone; we request timezone=UTC, so this is UTC.
        String now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MINUTES)
                .format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        String json = """
                {"latitude":52.52,"longitude":13.41,"timezone":"GMT",
                 "current":{"time":"%s","interval":900,"temperature_2m":%s,
                            "relative_humidity_2m":50,"precipitation":0.0,"wind_speed_10m":10.0}}
                """.formatted(now, number(celsius));
        wireMock.register(get(urlPathEqualTo(FORECAST_PATH)).willReturn(okJson(json)));
    }

    /** Every forecast request now fails with this HTTP status (e.g. 503 = outage). */
    public void failsWith(int httpStatus) {
        wireMock.register(get(urlPathEqualTo(FORECAST_PATH)).willReturn(aResponse().withStatus(httpStatus)));
    }

    /** How many forecast requests WireMock has received since the last reset. One per poll of one city. */
    public int forecastRequestCount() {
        return wireMock.find(getRequestedFor(urlPathEqualTo(FORECAST_PATH))).size();
    }

    /** JSON numbers must use "." as decimal separator, whatever the machine's language settings are. */
    private static String number(double value) {
        return String.format(Locale.ROOT, "%s", value);
    }
}
