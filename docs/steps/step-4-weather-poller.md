# Step 4 — weather-poller (code walkthrough)

**Goal of this step:** the service that brings real weather into the system. On a schedule it asks
subscription-api which cities are watched, geocodes new cities once, fetches current weather from the
public **Open-Meteo** API, stores each reading and publishes it to `weather.readings`, where
alert-evaluator (Step 3) consumes it.

With this step the pipeline runs end to end up to the alert: rule → reading → alert message.
Only the notifier (Step 5) and the gateway (Step 6) are still missing.

## 1. What was built

```
common/message/CityKeys          the ONE city-key rule, moved here from subscription-api's AlertRule
weather-poller/
  WeatherPollerApplication       @EnableScheduling, @ConfigurationPropertiesScan
  config/
    PollerProperties             poller.fallback-max-age, poller.subscription-api.*
    OpenMeteoProperties          openmeteo.* (base URLs, timeouts)
    HttpClientConfig             3 RestClients with timeouts; correlation-id interceptor (internal only)
    ClockConfig
  scheduling/WeatherPollingJob   @Scheduled(fixedDelay), one correlation id per cycle
  service/
    PollingService               one cycle; depends only on ports
    TrackedCityService           last-known city list (record / fallback)
    PollSummary                  (cities, polled, skipped, failed)
  port/                          WeatherProvider, GeocodingProvider, ActiveCitySource, WeatherUnavailableException
  domain/                        GeoLocation, WeatherSnapshot (OUR model)
  adapter/openmeteo/             OpenMeteoWeatherAdapter, OpenMeteoGeocodingAdapter + their JSON records
  resilience/
    ResilienceConfig             Retry + CircuitBreaker objects, "what is transient"
    ResilientWeatherProvider     Decorator: CircuitBreaker(Retry(adapter))
    SubscriptionApiClient        GET /internal/cities with CB + Retry + fallback
  persistence/                   TrackedCity, WeatherReading + repositories
  messaging/                     RabbitConfig (exchange), ReadingPublisher
  web/ReadingQueryController     GET /api/readings/latest?city=
  resources/application.yml, db/migration/V1__init.sql
docker-compose.yml               + poller-db, weather-poller (starts after alert-evaluator and subscription-api)
```

## 2. Follow one poll cycle through the code

| # | Where | What happens |
|---|---|---|
| 1 | `WeatherPollingJob.run` | Timer fires (`fixedDelay`: 10 min after the previous cycle ENDED). New UUID into the MDC: every log line, HTTP call and message of this cycle carries it. |
| 2 | `PollingService.pollAll` → `ActiveCitySource` = `SubscriptionApiClient` | `GET http://subscription-api:8081/internal/cities` with `X-Correlation-Id`, wrapped in CircuitBreaker(Retry(...)). Answer `["berlin"]`. |
| 3 | `TrackedCityService.recordActive` | `tracked_city(berlin)` inserted or its `last_seen_active_at` set to now. |
| 4 | `PollingService.resolveLocation` | Not geocoded yet → `OpenMeteoGeocodingAdapter.locate("berlin")` → `GET /v1/search?name=berlin&count=1…` → `GeoLocation(Berlin, DE, 52.52, 13.41)` → saved in `tracked_city`. Next cycles use the cache. |
| 5 | `WeatherProvider` = `ResilientWeatherProvider` (`@Primary`) | CircuitBreaker → Retry → `OpenMeteoWeatherAdapter.currentWeather` → `GET /v1/forecast?latitude=…&current=temperature_2m,…&timezone=UTC`. |
| 6 | `OpenMeteoWeatherAdapter.toSnapshot` | Their JSON (`temperature_2m`, `"time":"2026-12-11T16:00"`) → our `WeatherSnapshot` (`observedAt` = 16:00 UTC). |
| 7 | `PollingService.pollCity` | `new WeatherReading(UUID.randomUUID(), …)` → `readings.save` (own transaction). |
| 8 | `ReadingPublisher.publish` | `weather.readings`, key `reading.berlin`, header `x-correlation-id`. alert-evaluator's queue receives it. |
| 9 | back in `pollAll` / the job | `PollSummary(1 city, 1 polled, 0 skipped, 0 failed)` logged; MDC cleared. |

## 3. Failure cases, and what the code does about them

| Failure | Result | Where handled |
|---|---|---|
| Open-Meteo returns 503 / times out | Retried (3 attempts, 500 ms then 1 s). Still failing → `WeatherUnavailableException` → this city counts as *failed*, the others continue. | `ResilientWeatherProvider`, `PollingService` per-city try/catch |
| Open-Meteo down for a long time | After ≥ 50 % failures in the last 10 sequences (min. 5) the breaker OPENS: for 60 s no call is made at all, each city fails in microseconds. Then 3 trial calls. | `ResilienceConfig.circuitBreakerConfig` |
| Open-Meteo answers 400 | Not retried and not counted by the breaker (our request is wrong; repeating cannot help). | `ResilienceConfig.isTransient` |
| Answer lacks a value (e.g. no `wind_speed_10m`) | `WeatherUnavailableException("incomplete")`, never a silent 0.0. | `OpenMeteoWeatherAdapter.toSnapshot`, boxed `Double`s |
| subscription-api down | Retried, then the fallback: cities listed within the last 24 h. The cycle still runs. | `SubscriptionApiClient.fallback` |
| City unknown to geocoding ("Berln") | Marked `geocoding_failed`, skipped from now on (not asked every 10 minutes). | `PollingService.resolveLocation` |
| Geocoding API error (network) | Nothing stored; the city is *failed* this cycle and tried again next cycle. | same |
| RabbitMQ down when publishing | The reading is stored but not sent; city counted as failed. Accepted: the next cycle brings a new reading. | `PollingService` (documented) |
| The poller's own DB down | Cycle logs an ERROR; the schedule continues. | `WeatherPollingJob` |

## 4. Decisions taken in this step (beyond the Step 1 design)

| Decision | Why |
|---|---|
| **`CityKeys` moved to `common`** | Two services normalise city names (subscription-api for rules, poller for its cache and query API). One definition prevents them from silently disagreeing. `AlertRule.normalizeCityKey` now delegates to it. |
| **Resilience4j core modules, not the Spring Boot starter** | Retry and breaker are created in plain Java in `ResilienceConfig` and used in `ResilientWeatherProvider`: the pattern is visible in the code (ADR-09), and no AOP/annotation magic is involved. |
| **`minimumNumberOfCalls = 5`** (added to the design) | Resilience4j's default of 100 would mean the breaker practically never opens in this system. |
| **Only transient errors are retried / recorded** (I/O, 5xx, 429) | Retrying a 400 wastes calls; counting it would open the breaker because of our own bug. |
| `PollingService` is not `@Transactional` | A transaction around a cycle would hold a DB connection during slow HTTP calls. |
| Save, then publish, no confirm wait (unlike alert-evaluator) | A lost reading is replaced 10 minutes later; a lost alert is not. Different value, different guarantee. |
| `weather_reading` also stores name and coordinates | The row is exactly what was published; `GET /api/readings/latest` returns `toMessage()` without a join. |
| `TrackedCityService` between client and repository | Keeps `SubscriptionApiClient` about HTTP + resilience; the database logic of "last known list" is in one testable place. |
| `@Qualifier("openMeteoWeatherAdapter")` in the decorator | One constructor that both Spring and unit tests (with a fake provider) can use. |
| Correlation id sent to subscription-api, **not** to Open-Meteo | Internal tracing ids are none of an external service's business. |
| Geocoding: no retry/breaker | Called once per city; an error simply means "try again next cycle". |
| `POLLER_SUBSCRIPTIONAPI_BASEURL` in Compose | Spring's environment-variable mapping drops dashes; `POLLER_SUBSCRIPTION_API_BASE_URL` would be silently ignored. |
| `POLLER_INTERVAL` overridable in Compose | `POLLER_INTERVAL=PT1M docker compose up` for a live demo; default stays 10 min (Open-Meteo fair use). |
| Test fixtures are **recorded real Open-Meteo answers** | The adapter tests then prove we parse what the API really sends (they also confirmed that an unknown city has *no* `results` field). |
| weather-poller temporarily published on 8082 | Until the gateway step. |

## 5. Tests in this step

| Test | Kind | Proves |
|---|---|---|
| `CityKeysTest` (common) | unit | Normalisation rule |
| `OpenMeteoWeatherAdapterTest` | **WireMock** (real HTTP, in-process) | Real JSON → snapshot, request parameters, 503/429 thrown as-is, incomplete answers rejected |
| `OpenMeteoGeocodingAdapterTest` | **WireMock** | First match, unknown place → empty, spaces encoded, 500 thrown |
| `ResilientWeatherProviderTest` | unit, real Resilience4j | Retry until success, exhaustion → `WeatherUnavailableException`, 400 not retried/recorded, breaker opens after 5 sequences (5 failures, not 15) and then makes no call, half-open → closed |
| `ResilienceConfigTest` | unit | Which errors are transient |
| `SubscriptionApiClientTest` | **WireMock** | Success records cities and forwards the correlation id; 503 → 3 attempts → fallback; unreachable → fallback |
| `PollingServiceTest` | unit (Mockito) | Store + publish with same id, geocode once, unknown place skipped and remembered, per-city failure isolation, geocoding error not permanent, broker failure counted |
| `TrackedCityServiceTest` | unit | Insert/refresh, normalise + de-duplicate, fallback window |
| `ReadingPublisherTest` | unit | Exchange, slug routing key, correlation header |
| `WeatherPollingJobTest` | unit | Correlation id per cycle and cleanup; errors do not escape |
| `ReadingQueryControllerTest` | `@WebMvcTest` | Normalised lookup, 404 problem+json |
| `TrackedCityTest` | unit | Geocoding states |
| `WeatherPollerIT` | Testcontainers Postgres + RabbitMQ + WireMock | Full cycle: geocode, poll, store, publish with the same cycle id on HTTP and AMQP, query API, cache on second cycle; fallback when subscription-api returns 503 |

Result on the development machine: **42 new unit tests passed (137 in total), including the
WireMock tests, which make real HTTP calls. The 2 new integration tests were skipped (10 in total)
because no Docker is installed there.**

## 6. Not verified yet

- `WeatherPollerIT` and `docker compose up` (no Docker on this machine). In particular: the scheduler
  firing in the container, Flyway + Hibernate validation of the new tables, and the Compose
  environment-variable names.
- The real Open-Meteo API was called once, by hand, to record the test fixtures; the running service
  has not called it yet.
- Known limitations (architecture §13): single poller instance (two would poll twice), first
  geocoding match wins ("Paris"), `weather_reading` grows without a retention policy.
