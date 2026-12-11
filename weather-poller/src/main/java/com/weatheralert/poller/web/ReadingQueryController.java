package com.weatheralert.poller.web;

import com.weatheralert.common.message.CityKeys;
import com.weatheralert.common.message.WeatherReadingMessage;
import com.weatheralert.poller.persistence.WeatherReading;
import com.weatheralert.poller.persistence.WeatherReadingRepository;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * {@code GET /api/readings/latest?city=Berlin} (UC-08): the newest stored reading of a city.
 *
 * <p>The response body is the same {@link WeatherReadingMessage} that was published, so API users and
 * message consumers see one shape. The city is normalised with the shared {@link CityKeys}, so
 * "  BERLIN " finds "berlin".
 *
 * <p>Unknown city / nothing polled yet → 404 problem+json ({@code ResponseStatusException} is rendered as
 * RFC 7807 because {@code spring.mvc.problemdetails.enabled} is true).
 */
@RestController
@RequestMapping("/api/readings")
public class ReadingQueryController {

    private final WeatherReadingRepository readings;

    public ReadingQueryController(WeatherReadingRepository readings) {
        this.readings = readings;
    }

    @GetMapping("/latest")
    public WeatherReadingMessage latest(@RequestParam String city) {
        String cityKey = CityKeys.normalize(city);
        return readings.findFirstByCityKeyOrderByPolledAtDesc(cityKey)
                .map(WeatherReading::toMessage)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "No reading for city '" + cityKey + "' yet"));
    }
}
