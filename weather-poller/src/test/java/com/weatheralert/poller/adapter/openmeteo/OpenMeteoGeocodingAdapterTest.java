package com.weatheralert.poller.adapter.openmeteo;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.weatheralert.poller.domain.GeoLocation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;

import java.util.Optional;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static com.weatheralert.poller.Fixtures.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OpenMeteoGeocodingAdapterTest {

    @RegisterExtension
    static WireMockExtension openMeteo = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private OpenMeteoGeocodingAdapter adapter() {
        return new OpenMeteoGeocodingAdapter(RestClient.builder().baseUrl(openMeteo.baseUrl()).build());
    }

    @Test
    void firstMatchBecomesOurLocation() {
        openMeteo.stubFor(get(urlPathEqualTo("/v1/search")).willReturn(okJson(json("geocoding-berlin.json"))));

        Optional<GeoLocation> location = adapter().locate("berlin");

        assertThat(location).contains(new GeoLocation("Berlin", "DE", 52.52437, 13.41053));
        openMeteo.verify(getRequestedFor(urlPathEqualTo("/v1/search"))
                .withQueryParam("name", equalTo("berlin"))
                .withQueryParam("count", equalTo("1")));
    }

    @Test
    void unknownPlaceIsEmptyNotAnError() {
        // Real answer for a nonsense name: no "results" field at all.
        openMeteo.stubFor(get(urlPathEqualTo("/v1/search")).willReturn(okJson(json("geocoding-none.json"))));

        assertThat(adapter().locate("berln xyzq")).isEmpty();
    }

    @Test
    void nameWithSpacesIsSentCorrectly() {
        openMeteo.stubFor(get(urlPathEqualTo("/v1/search")).willReturn(okJson(json("geocoding-none.json"))));

        adapter().locate("new york");

        // WireMock compares the DECODED value: proves the space survived the URL encoding.
        openMeteo.verify(getRequestedFor(urlPathEqualTo("/v1/search")).withQueryParam("name", equalTo("new york")));
    }

    @Test
    void serverErrorIsThrownSoTheCityIsRetriedNextCycle() {
        openMeteo.stubFor(get(urlPathEqualTo("/v1/search")).willReturn(aResponse().withStatus(500)));

        assertThatThrownBy(() -> adapter().locate("berlin")).isInstanceOf(HttpServerErrorException.class);
    }
}
