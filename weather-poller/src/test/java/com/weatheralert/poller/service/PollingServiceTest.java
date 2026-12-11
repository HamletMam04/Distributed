package com.weatheralert.poller.service;

import com.weatheralert.common.message.WeatherReadingMessage;
import com.weatheralert.poller.domain.GeoLocation;
import com.weatheralert.poller.messaging.ReadingPublisher;
import com.weatheralert.poller.persistence.TrackedCity;
import com.weatheralert.poller.persistence.TrackedCityRepository;
import com.weatheralert.poller.persistence.WeatherReading;
import com.weatheralert.poller.persistence.WeatherReadingRepository;
import com.weatheralert.poller.port.ActiveCitySource;
import com.weatheralert.poller.port.GeocodingProvider;
import com.weatheralert.poller.port.WeatherProvider;
import com.weatheralert.poller.port.WeatherUnavailableException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.AmqpConnectException;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static com.weatheralert.poller.Fixtures.BERLIN;
import static com.weatheralert.poller.Fixtures.MILD;
import static com.weatheralert.poller.Fixtures.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * One poll cycle with every port and repository mocked. Because PollingService depends only on interfaces,
 * no HTTP, broker or database is involved.
 */
@ExtendWith(MockitoExtension.class)
class PollingServiceTest {

    @Mock
    private ActiveCitySource citySource;
    @Mock
    private GeocodingProvider geocoding;
    @Mock
    private WeatherProvider weather;
    @Mock
    private TrackedCityRepository cities;
    @Mock
    private WeatherReadingRepository readings;
    @Mock
    private ReadingPublisher publisher;

    private PollingService service;

    @BeforeEach
    void setUp() {
        service = new PollingService(citySource, geocoding, weather, cities, readings, publisher,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static TrackedCity geocodedBerlin() {
        TrackedCity city = new TrackedCity("berlin", NOW);
        city.geocoded(BERLIN);
        return city;
    }

    @Test
    void geocodedCityIsPolledStoredAndPublishedWithTheSameId() {
        when(citySource.activeCityKeys()).thenReturn(List.of("berlin"));
        when(cities.findById("berlin")).thenReturn(Optional.of(geocodedBerlin()));
        when(weather.currentWeather(BERLIN)).thenReturn(MILD);

        PollSummary summary = service.pollAll();

        assertThat(summary).isEqualTo(new PollSummary(1, 1, 0, 0));
        ArgumentCaptor<WeatherReading> stored = ArgumentCaptor.forClass(WeatherReading.class);
        ArgumentCaptor<WeatherReadingMessage> sent = ArgumentCaptor.forClass(WeatherReadingMessage.class);
        verify(readings).save(stored.capture());
        verify(publisher).publish(sent.capture());
        assertThat(sent.getValue().messageId()).isEqualTo(stored.getValue().getId());
        assertThat(sent.getValue().cityKey()).isEqualTo("berlin");
        assertThat(sent.getValue().resolvedName()).isEqualTo("Berlin");
        assertThat(sent.getValue().temperatureC()).isEqualTo(3.1);
        assertThat(sent.getValue().polledAt()).isEqualTo(NOW);
        verify(geocoding, never()).locate(anyString());   // cached coordinates were used
    }

    @Test
    void newCityIsGeocodedOnceAndTheResultIsCached() {
        TrackedCity fresh = new TrackedCity("berlin", NOW);
        when(citySource.activeCityKeys()).thenReturn(List.of("berlin"));
        when(cities.findById("berlin")).thenReturn(Optional.of(fresh));
        when(geocoding.locate("berlin")).thenReturn(Optional.of(BERLIN));
        when(weather.currentWeather(BERLIN)).thenReturn(MILD);

        service.pollAll();

        assertThat(fresh.isGeocoded()).isTrue();
        verify(cities).save(fresh);
    }

    @Test
    void unknownPlaceIsMarkedAndSkippedWithoutCallingTheWeatherApi() {
        TrackedCity typo = new TrackedCity("berln", NOW);
        when(citySource.activeCityKeys()).thenReturn(List.of("berln"));
        when(cities.findById("berln")).thenReturn(Optional.of(typo));
        when(geocoding.locate("berln")).thenReturn(Optional.empty());

        PollSummary summary = service.pollAll();

        assertThat(summary).isEqualTo(new PollSummary(1, 0, 1, 0));
        assertThat(typo.isGeocodingFailed()).isTrue();
        verify(cities).save(typo);
        verify(weather, never()).currentWeather(any());
    }

    @Test
    void cityThatFailedGeocodingEarlierIsNotLookedUpAgain() {
        TrackedCity typo = new TrackedCity("berln", NOW);
        typo.markGeocodingFailed();
        when(citySource.activeCityKeys()).thenReturn(List.of("berln"));
        when(cities.findById("berln")).thenReturn(Optional.of(typo));

        assertThat(service.pollAll()).isEqualTo(new PollSummary(1, 0, 1, 0));
        verify(geocoding, never()).locate(anyString());
    }

    @Test
    void oneFailingCityDoesNotStopTheOthers() {
        TrackedCity yerevan = new TrackedCity("yerevan", NOW);
        GeoLocation yerevanLocation = new GeoLocation("Yerevan", "AM", 40.18, 44.51);
        yerevan.geocoded(yerevanLocation);
        when(citySource.activeCityKeys()).thenReturn(List.of("berlin", "yerevan"));
        when(cities.findById("berlin")).thenReturn(Optional.of(geocodedBerlin()));
        when(cities.findById("yerevan")).thenReturn(Optional.of(yerevan));
        when(weather.currentWeather(BERLIN)).thenThrow(new WeatherUnavailableException("circuit open"));
        when(weather.currentWeather(yerevanLocation)).thenReturn(MILD);

        PollSummary summary = service.pollAll();

        assertThat(summary).isEqualTo(new PollSummary(2, 1, 0, 1));
        verify(publisher).publish(any());   // only Yerevan
    }

    @Test
    void geocodingErrorIsAFailureForThisCycleNotAPermanentMark() {
        TrackedCity fresh = new TrackedCity("berlin", NOW);
        when(citySource.activeCityKeys()).thenReturn(List.of("berlin"));
        when(cities.findById("berlin")).thenReturn(Optional.of(fresh));
        when(geocoding.locate("berlin")).thenThrow(new RuntimeException("network down"));

        assertThat(service.pollAll()).isEqualTo(new PollSummary(1, 0, 0, 1));
        assertThat(fresh.isGeocodingFailed()).isFalse();   // tried again next cycle
        verify(cities, never()).save(any());
    }

    @Test
    void brokerFailureCountsTheCityAsFailed() {
        when(citySource.activeCityKeys()).thenReturn(List.of("berlin"));
        when(cities.findById("berlin")).thenReturn(Optional.of(geocodedBerlin()));
        when(weather.currentWeather(BERLIN)).thenReturn(MILD);
        doThrow(new AmqpConnectException(new java.net.ConnectException("refused"))).when(publisher).publish(any());

        assertThat(service.pollAll()).isEqualTo(new PollSummary(1, 0, 0, 1));
        verify(readings).save(any());   // stored, not sent: known and accepted (see PollingService comment)
    }

    @Test
    void noActiveCitiesMeansAnEmptyCycle() {
        when(citySource.activeCityKeys()).thenReturn(List.of());
        lenient().when(cities.findById(anyString())).thenReturn(Optional.empty());

        assertThat(service.pollAll()).isEqualTo(new PollSummary(0, 0, 0, 0));
        verify(weather, never()).currentWeather(any());
    }
}
