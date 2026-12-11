# Class Diagram — `weather-poller`

The structure is **ports and adapters**. `PollingService` depends only on the interfaces
(`ActiveCitySource`, `WeatherProvider`, `GeocodingProvider`). The Open-Meteo and
subscription-api details stay behind them.

| Package | Classes |
|---|---|
| `com.weatheralert.poller` | `WeatherPollerApplication` (`@EnableScheduling`) |
| `…poller.scheduling` | `WeatherPollingJob` |
| `…poller.service` | `PollingService` |
| `…poller.port` | `WeatherProvider`, `GeocodingProvider`, `ActiveCitySource`, `WeatherUnavailableException` |
| `…poller.domain` | `WeatherSnapshot`, `GeoLocation` |
| `…poller.adapter.openmeteo` | `OpenMeteoWeatherAdapter`, `OpenMeteoGeocodingAdapter`, `OpenMeteoForecastResponse`, `OpenMeteoGeocodingResponse`, `OpenMeteoProperties` |
| `…poller.resilience` | `ResilientWeatherProvider`, `SubscriptionApiClient` |
| `…poller.persistence` | `TrackedCity`, `TrackedCityRepository`, `WeatherReading`, `WeatherReadingRepository` |
| `…poller.messaging` | `ReadingPublisher`, `RabbitConfig` |
| `…poller.web` | `ReadingQueryController` |

```mermaid
classDiagram
    direction TB

    class WeatherPollingJob {
        <<Component>>
        -PollingService pollingService
        +run() void  Scheduled fixedDelay poller.interval
    }

    class PollingService {
        <<Service>>
        -ActiveCitySource citySource
        -GeocodingProvider geocoding
        -WeatherProvider weather
        -TrackedCityRepository cities
        -WeatherReadingRepository readings
        -ReadingPublisher publisher
        -Clock clock
        +pollAll() PollSummary
        -pollCity(String cityKey) void
        -resolveLocation(String cityKey) Optional~GeoLocation~
    }

    class ActiveCitySource {
        <<interface>>
        +activeCityKeys() List~String~
    }
    class WeatherProvider {
        <<interface>>
        +currentWeather(GeoLocation) WeatherSnapshot
    }
    class GeocodingProvider {
        <<interface>>
        +locate(String cityName) Optional~GeoLocation~
    }

    class GeoLocation {
        <<record>>
        +String resolvedName
        +String countryCode
        +double latitude
        +double longitude
    }
    class WeatherSnapshot {
        <<record>>
        +double temperatureC
        +double windSpeedKmh
        +double precipitationMm
        +double humidityPct
        +Instant observedAt
    }

    class OpenMeteoWeatherAdapter {
        <<Component, Adapter>>
        -RestClient restClient
        +currentWeather(GeoLocation) WeatherSnapshot
        +toSnapshot(OpenMeteoForecastResponse) WeatherSnapshot
    }
    class OpenMeteoGeocodingAdapter {
        <<Component, Adapter>>
        -RestClient restClient
        +locate(String cityName) Optional~GeoLocation~
    }
    class OpenMeteoForecastResponse {
        <<record, Open-Meteo JSON>>
        +double latitude
        +double longitude
        +Current current
    }
    class OpenMeteoGeocodingResponse {
        <<record, Open-Meteo JSON>>
        +List~Result~ results
    }

    class ResilientWeatherProvider {
        <<Primary Component, Decorator>>
        -WeatherProvider delegate
        -CircuitBreaker circuitBreaker
        -Retry retry
        +currentWeather(GeoLocation) WeatherSnapshot
    }

    class SubscriptionApiClient {
        <<Component>>
        -RestClient restClient
        -CircuitBreaker circuitBreaker
        -Retry retry
        -TrackedCityRepository fallbackSource
        +activeCityKeys() List~String~
        -fallback(Throwable) List~String~
    }

    class WeatherUnavailableException {
        <<RuntimeException>>
    }

    class TrackedCity {
        <<Entity tracked_city>>
        -String cityKey
        -String resolvedName
        -String countryCode
        -Double latitude
        -Double longitude
        -boolean geocodingFailed
        -Instant lastSeenActiveAt
        +isGeocoded() boolean
    }
    class WeatherReading {
        <<Entity weather_reading>>
        -UUID id
        -String cityKey
        -double temperatureC
        -double windSpeedKmh
        -double precipitationMm
        -double humidityPct
        -Instant observedAt
        -Instant polledAt
        +toMessage(TrackedCity) WeatherReadingMessage
    }
    class TrackedCityRepository {
        <<interface, Repository>>
        +findByLastSeenActiveAtAfter(Instant) List~TrackedCity~
    }
    class WeatherReadingRepository {
        <<interface, Repository>>
        +findFirstByCityKeyOrderByPolledAtDesc(String) Optional~WeatherReading~
    }

    class ReadingPublisher {
        <<Component, Publisher>>
        -RabbitTemplate rabbitTemplate
        +publish(WeatherReadingMessage) void
    }
    class ReadingQueryController {
        <<RestController /api/readings>>
        +latest(String city) WeatherReadingMessage
    }

    WeatherPollingJob --> PollingService
    PollingService --> ActiveCitySource
    PollingService --> GeocodingProvider
    PollingService --> WeatherProvider
    PollingService --> TrackedCityRepository
    PollingService --> WeatherReadingRepository
    PollingService --> ReadingPublisher

    OpenMeteoWeatherAdapter ..|> WeatherProvider
    OpenMeteoGeocodingAdapter ..|> GeocodingProvider
    ResilientWeatherProvider ..|> WeatherProvider
    ResilientWeatherProvider o-- OpenMeteoWeatherAdapter : delegate
    SubscriptionApiClient ..|> ActiveCitySource
    SubscriptionApiClient --> TrackedCityRepository : fallback

    OpenMeteoWeatherAdapter ..> OpenMeteoForecastResponse : reads
    OpenMeteoWeatherAdapter ..> WeatherSnapshot : creates
    OpenMeteoGeocodingAdapter ..> OpenMeteoGeocodingResponse : reads
    OpenMeteoGeocodingAdapter ..> GeoLocation : creates
    ResilientWeatherProvider ..> WeatherUnavailableException : throws

    TrackedCityRepository ..> TrackedCity
    WeatherReadingRepository ..> WeatherReading
    ReadingQueryController --> WeatherReadingRepository
```

## Notes

- **Which `WeatherProvider` gets injected?** Both `OpenMeteoWeatherAdapter` and
  `ResilientWeatherProvider` implement it. The decorator is `@Primary`, so `PollingService`
  receives it. The decorator itself takes the adapter by its concrete type (or with
  `@Qualifier("openMeteo")`), so it never wraps itself.
- `ResilientWeatherProvider.currentWeather` =
  `CircuitBreaker.decorateSupplier(cb, Retry.decorateSupplier(retry, () -> delegate.currentWeather(loc))).get()`.
  `CallNotPermittedException` (open circuit) and exhausted retries are wrapped in
  `WeatherUnavailableException`. `PollingService` catches it **per city**.
- `SubscriptionApiClient.activeCityKeys()`: on success, it upserts every key into
  `tracked_city` with `lastSeenActiveAt = now`. On failure, `fallback` returns the keys seen
  within the last 24 h.
- **Why `OpenMeteoForecastResponse` is separate from `WeatherSnapshot`:** the first mirrors
  *their* JSON (`temperature_2m`, `wind_speed_10m`, …). The second is *our* model. If
  Open-Meteo renames a field, only the adapter and its record change.
- `PollSummary` (record: `citiesPolled`, `citiesFailed`) is returned for logging and for tests.
