package com.weatheralert.poller.service;

import com.weatheralert.poller.config.PollerProperties;
import com.weatheralert.poller.persistence.TrackedCity;
import com.weatheralert.poller.persistence.TrackedCityRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static com.weatheralert.poller.Fixtures.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TrackedCityServiceTest {

    @Mock
    private TrackedCityRepository repository;

    private TrackedCityService service() {
        PollerProperties props = new PollerProperties(Duration.ofHours(24), null);
        return new TrackedCityService(repository, props, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void newCitiesAreInsertedKnownOnesAreRefreshed() {
        TrackedCity known = new TrackedCity("berlin", NOW.minus(Duration.ofHours(5)));
        when(repository.findById("berlin")).thenReturn(Optional.of(known));
        when(repository.findById("yerevan")).thenReturn(Optional.empty());

        List<String> keys = service().recordActive(List.of("berlin", "yerevan"));

        assertThat(keys).containsExactly("berlin", "yerevan");
        assertThat(known.getLastSeenActiveAt()).isEqualTo(NOW);
        ArgumentCaptor<TrackedCity> inserted = ArgumentCaptor.forClass(TrackedCity.class);
        verify(repository).save(inserted.capture());
        assertThat(inserted.getValue().getCityKey()).isEqualTo("yerevan");
    }

    @Test
    void keysAreNormalisedAndDeduplicated() {
        when(repository.findById("new york")).thenReturn(Optional.empty());

        assertThat(service().recordActive(List.of("New  York", "new york"))).containsExactly("new york");
        verify(repository, times(1)).findById("new york");
    }

    @Test
    void fallbackAsksForCitiesSeenWithinTheMaxAge() {
        when(repository.findByLastSeenActiveAtAfterOrderByCityKey(NOW.minus(Duration.ofHours(24))))
                .thenReturn(List.of(new TrackedCity("berlin", NOW)));

        assertThat(service().recentlyActive()).containsExactly("berlin");
    }
}
