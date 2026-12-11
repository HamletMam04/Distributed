# Class Diagram — `weather-poller`

Matches the code of Step 4 (`weather-poller/src/main/java/com/weatheralert/poller`).

The structure is **ports and adapters**. `PollingService` depends only on the interfaces
(`ActiveCitySource`, `GeocodingProvider`, `WeatherProvider`). The Open-Meteo and
subscription-api details stay behind them.

| Package | Classes |
|---|---|
| `com.weatheralert.poller` | `WeatherPollerApplication` (`@EnableScheduling`, `@ConfigurationPropertiesScan`) |
| `…poller.config` | `PollerProperties`, `OpenMeteoProperties`, `HttpClientConfig`, `ClockConfig` |
| `…poller.scheduling` | `WeatherPollingJob` |
| `…poller.service` | `PollingService`, `TrackedCityService`, `PollSummary` |
| `…poller.port` | `WeatherProvider`, `GeocodingProvider`, `ActiveCitySource`, `WeatherUnavailableException` |
| `…poller.domain` | `WeatherSnapshot`, `GeoLocation` |
| `…poller.adapter.openmeteo` | `OpenMeteoWeatherAdapter`, `OpenMeteoGeocodingAdapter`, `OpenMeteoForecastResponse`, `OpenMeteoGeocodingResponse` |
| `…poller.resilience` | `ResilientWeatherProvider`, `SubscriptionApiClient`, `ResilienceConfig` |
| `…poller.persistence` | `TrackedCity`, `TrackedCityRepository`, `WeatherReading`, `WeatherReadingRepository` |
| `…poller.messaging` | `ReadingPublisher`, `RabbitConfig` |
| `…poller.web` | `ReadingQueryController` |

```mermaid
classDiagram
    direction TB

    class WeatherPollingJob {
        <<Component>>
        -PollingService pollingService
        +run() void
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
        -pollCity(String cityKey) boolean
        -resolveLocation(String cityKey) Optional
    }

    class PollSummary {
        <<record>>
        int cities
        int polled
        int skipped
        int failed
    }

    class TrackedCityService {
        <<Service>>
        +recordActive(List keys) List
        +recentlyActive() List
    }

    class ActiveCitySource {
        <<interface, port>>
        +activeCityKeys() List
    }
    class WeatherProvider {
        <<interface, port>>
        +currentWeather(GeoLocation) WeatherSnapshot
    }
    class GeocodingProvider {
        <<interface, port>>
        +locate(String cityName) Optional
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
        ~toSnapshot(OpenMeteoForecastResponse)$ WeatherSnapshot
    }
    class OpenMeteoGeocodingAdapter {
        <<Component, Adapter>>
        -RestClient restClient
        +locate(String cityName) Optional
        ~toLocation(OpenMeteoGeocodingResponse)$ Optional
    }
    class OpenMeteoForecastResponse {
        <<record, their JSON>>
    }
    class OpenMeteoGeocodingResponse {
        <<record, their JSON>>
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
        -TrackedCityService trackedCities
        +activeCityKeys() List
        -fallback(RuntimeException) List
    }

    class ResilienceConfig {
        <<Configuration>>
        +isTransient(Throwable)$ boolean
        +openMeteoRetry() Retry
        +openMeteoCircuitBreaker() CircuitBreaker
        +subscriptionApiRetry() Retry
        +subscriptionApiCircuitBreaker() CircuitBreaker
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
        +seenActive(Instant) void
        +geocoded(GeoLocation) void
        +markGeocodingFailed() void
        +isGeocoded() boolean
        +location() Optional
    }
    class WeatherReading {
        <<Entity weather_reading>>
        -UUID id
        -String cityKey
        -String resolvedName
        -double latitude
        -double longitude
        -double temperatureC
        -double windSpeedKmh
        -double precipitationMm
        -double humidityPct
        -Instant observedAt
        -Instant polledAt
        +toMessage() WeatherReadingMessage
    }
    class TrackedCityRepository {
        <<interface, Repository>>
        +findByLastSeenActiveAtAfterOrderByCityKey(Instant) List
    }
    class WeatherReadingRepository {
        <<interface, Repository>>
        +findFirstByCityKeyOrderByPolledAtDesc(String) Optional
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
    PollingService ..> PollSummary

    OpenMeteoWeatherAdapter ..|> WeatherProvider
    OpenMeteoGeocodingAdapter ..|> GeocodingProvider
    ResilientWeatherProvider ..|> WeatherProvider
    ResilientWeatherProvider o-- OpenMeteoWeatherAdapter : delegate
    SubscriptionApiClient ..|> ActiveCitySource
    SubscriptionApiClient --> TrackedCityService : record / fallback
    TrackedCityService --> TrackedCityRepository
    ResilienceConfig ..> ResilientWeatherProvider : Retry, CircuitBreaker
    ResilienceConfig ..> SubscriptionApiClient : Retry, CircuitBreaker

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
  receives it. The decorator itself asks for `@Qualifier("openMeteoWeatherAdapter")`, so it never
  wraps itself.
- `ResilientWeatherProvider.currentWeather` =
  `CircuitBreaker.decorateSupplier(cb, Retry.decorateSupplier(retry, () -> delegate.currentWeather(loc))).get()`.
  `CallNotPermittedException` (open circuit) and exhausted retries become
  `WeatherUnavailableException`. `PollingService` catches failures **per city**.
- **Retry and breaker react only to transient errors** (`ResilienceConfig.isTransient`: I/O errors,
  HTTP 5xx, HTTP 429). A 400 is neither retried nor counted against Open-Meteo's health.
- `SubscriptionApiClient.activeCityKeys()`: on success, `TrackedCityService.recordActive` upserts
  every key with `lastSeenActiveAt = now`. On any failure, `fallback` returns the keys seen within
  `poller.fallback-max-age` (24 h). It never throws.
- **Geocoding states** in `TrackedCity`: not tried → geocoded (cached forever) or failed (unknown
  place, not asked again). A geocoding *error* (network) stores nothing, so the next cycle retries.
- **Why `OpenMeteoForecastResponse` is separate from `WeatherSnapshot`:** the first mirrors
  *their* JSON (`temperature_2m`, `wind_speed_10m`, …) and is package-private. The second is
  *our* model. If Open-Meteo renames a field, only the adapter package changes.
- `PollingService` is **not** `@Transactional`: no DB connection is held during HTTP calls.
  It saves the reading, then publishes; if publishing fails, the city counts as failed for the cycle.
- `WeatherReading.id` = `messageId` of the published message. The row stores the place too, so it
  is exactly what was published and `toMessage()` needs no other data.
- `HttpClientConfig` builds three `RestClient`s (forecast, geocoding, subscription-api) with
  2 s / 5 s timeouts. Only the subscription-api client forwards `X-Correlation-Id`.
