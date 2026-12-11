package com.weatheralert.poller.web;

import com.weatheralert.poller.persistence.WeatherReading;
import com.weatheralert.poller.persistence.WeatherReadingRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Optional;
import java.util.UUID;

import static com.weatheralert.poller.Fixtures.BERLIN;
import static com.weatheralert.poller.Fixtures.MILD;
import static com.weatheralert.poller.Fixtures.NOW;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ReadingQueryController.class)
class ReadingQueryControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private WeatherReadingRepository readings;

    @Test
    void latestReadingOfANormalisedCity() throws Exception {
        WeatherReading reading = new WeatherReading(UUID.randomUUID(), "berlin", BERLIN, MILD, NOW);
        when(readings.findFirstByCityKeyOrderByPolledAtDesc("berlin")).thenReturn(Optional.of(reading));

        mvc.perform(get("/api/readings/latest").param("city", "  BERLIN "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messageId").value(reading.getId().toString()))
                .andExpect(jsonPath("$.resolvedName").value("Berlin"))
                .andExpect(jsonPath("$.temperatureC").value(3.1))
                .andExpect(jsonPath("$.observedAt").value("2026-12-11T16:00:00Z"));
    }

    @Test
    void cityWithoutReadingsIs404ProblemDetail() throws Exception {
        when(readings.findFirstByCityKeyOrderByPolledAtDesc("atlantis")).thenReturn(Optional.empty());

        mvc.perform(get("/api/readings/latest").param("city", "Atlantis"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.detail").value("No reading for city 'atlantis' yet"));
    }
}
