package com.weatheralert.poller.persistence;

import org.junit.jupiter.api.Test;

import static com.weatheralert.poller.Fixtures.BERLIN;
import static com.weatheralert.poller.Fixtures.NOW;
import static org.assertj.core.api.Assertions.assertThat;

class TrackedCityTest {

    @Test
    void newCityHasNoLocationUntilGeocoded() {
        TrackedCity city = new TrackedCity("berlin", NOW);
        assertThat(city.isGeocoded()).isFalse();
        assertThat(city.location()).isEmpty();

        city.geocoded(BERLIN);

        assertThat(city.isGeocoded()).isTrue();
        assertThat(city.location()).contains(BERLIN);
    }

    @Test
    void successfulGeocodingClearsAnEarlierFailure() {
        TrackedCity city = new TrackedCity("berlin", NOW);
        city.markGeocodingFailed();

        city.geocoded(BERLIN);

        assertThat(city.isGeocodingFailed()).isFalse();
    }
}
