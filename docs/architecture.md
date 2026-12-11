# Weather Alert System — Architecture

Diagrams live in `docs/uml/`. Patterns are explained in `design-patterns.md`.
Every important decision has a short ADR in §12, with the alternatives that were rejected.

---

## 1. Overview

**Style:** event-driven microservices behind an API gateway, each with its own database.
**Communication:** REST (synchronous) at the edge and for one internal query, RabbitMQ
(asynchronous publish/subscribe) for the processing pipeline.

```
          REST                       REST (internal query)
client ─────────► gateway ──► subscription-api ◄──────────── weather-poller ──► Open-Meteo
                     │               │ rule events                 │ readings
                     │               ▼                             ▼
                     │        ┌──────────── RabbitMQ ─────────────────┐
                     │        │ subscription.rules  weather.readings  │
                     │        └───────────┬───────────────────────────┘
                     │                    ▼
                     ├──────────────► alert-evaluator ── alerts ──► RabbitMQ (weather.alerts)
                     │                                                    │
                     └──────────────────────────────────────────────► notifier ──► console / webhook / SMTP
```

## 2. Why distributed and not a monolith?

**Honest assessment:** at this scale (a few users, a few cities) a modular monolith would
be *simpler* and perfectly adequate. Splitting into services is justified by the course goal
and by **real differences** between the parts:

| Concern | What differs between the parts | How the split helps |
|---|---|---|
| **Rhythm** | CRUD is request-driven, polling is timer-driven, evaluation and delivery are event-driven. | Each service has a single trigger type, so it is easier to reason about. |
| **Failure isolation** | Open-Meteo, SMTP and user webhooks are all external and can fail. | An SMTP outage only affects notifier; messages wait in the queue. An Open-Meteo outage only affects poller. Rule CRUD keeps working in both cases. |
| **Load profile** | Poller is I/O-bound on an external API (rate-limited). The evaluator's work grows with rules × readings. Notifier is I/O-bound on slow channels. | Each can be scaled independently: run 3 notifier instances on the same queue without touching the others. |
| **Buffering** | Bursts (all cities polled at once → many readings → many alerts). | Queues absorb bursts; slow consumers do not slow down producers. |
| **Change independence** | Adding SMS touches only notifier. A new condition touches only alert-evaluator (and the shared enum). | Smaller deployments, smaller blast radius. |

**Costs we accept** (and design for):

| Cost | Mitigation in this design |
|---|---|
| Network failures between services | Retry + circuit breaker (§8), durable queues + DLQ (§6.5) |
| Duplicate messages (at-least-once delivery) | Idempotent consumers, deterministic `alertId` (§6.6) |
| Eventual consistency (a new rule is not instantly known to the evaluator) | Acceptable: the next poll is minutes away anyway |
| Harder debugging across processes | Correlation id in HTTP headers, AMQP headers and every log line (§9) |
| More moving parts to run | One `docker compose up --build` (§10) |
| Dual write (DB + broker) | Publish-after-commit plus a documented limitation; outbox is future work (§13) |

## 3. Service boundaries

Boundaries follow **business capabilities**, one reason to change per service.

| Service | Port | Responsibility | Owns (DB) | Exposes (REST) | Consumes | Publishes |
|---|---|---|---|---|---|---|
| **gateway** | 8080 | The only entry point. Routing and correlation id. **No business logic.** | — (stateless) | `/api/**` → routes | — | — |
| **subscription-api** | 8081 | Source of truth for alert rules. | `subscription_db` | `/api/rules` CRUD, `/internal/cities` | — | `RuleChangedEvent` |
| **weather-poller** | 8082 | Getting weather data from the outside world. | `poller_db` | `/api/readings/latest` | REST `/internal/cities`, Open-Meteo | `WeatherReadingMessage` |
| **alert-evaluator** | 8083 | Deciding *whether* something must be notified. | `evaluator_db` | `/api/alerts` | `WeatherReadingMessage`, `RuleChangedEvent` | `AlertTriggeredMessage` |
| **notifier** | 8084 | Deciding *how* to notify, and doing it reliably. | `notifier_db` | `/api/notifications` | `AlertTriggeredMessage` | — |
| **common** (library) | — | Message contracts (records/enums), messaging names, consumer base class. | — | — | — | — |

**Why `common` is deliberately small:** a shared library that contains business logic couples
services together at compile time (a "distributed monolith"). `common` contains only
*contracts* (what goes on the wire) and *infrastructure* (exchange names, the Template Method
base consumer). No entity, no repository, no business rule lives there.

## 4. Data ownership (Database-per-service)

Each service has its **own PostgreSQL container**, its own credentials and its own Flyway
migrations. No service has the connection string of another service's database. Data is
shared **only** through REST APIs or events.

### 4.1 subscription-api → `subscription_db`

| Table `alert_rule` | Type | Notes |
|---|---|---|
| `id` | UUID PK | Generated by the application. |
| `user_id` | varchar(100) | No auth; plain owner identifier. Indexed. |
| `city` | varchar(100) | As typed by the user (for display). |
| `city_key` | varchar(100) | `lower(trim(city))`. Indexed. Used for matching. |
| `condition_type` | varchar(30) | Enum `Condition` stored as its name. (`condition` is a reserved word in several SQL dialects.) |
| `threshold` | double | Unit depends on condition. |
| `channel` | varchar(10) | Enum `ChannelType`. |
| `channel_target` | varchar(320) | URL (WEBHOOK), e-mail (EMAIL), null (CONSOLE). |
| `active` | boolean | |
| `version` | bigint | JPA `@Version`: optimistic locking **and** event ordering. |
| `created_at`, `updated_at` | timestamptz | |

### 4.2 weather-poller → `poller_db`

| Table `tracked_city` | | Table `weather_reading` | |
|---|---|---|---|
| `city_key` PK | | `id` UUID PK (= `messageId` of the published message) | |
| `resolved_name` | e.g. "Berlin" | `city_key` | indexed with `polled_at` |
| `country_code` | e.g. "DE" | `resolved_name`, `latitude`, `longitude` | place at polling time (row = exactly what was published) |
| | | `temperature_c`, `wind_speed_kmh`, `precipitation_mm`, `humidity_pct` | |
| `latitude`, `longitude` | null until geocoded | `observed_at` | Open-Meteo's timestamp |
| `geocoding_failed` | boolean | `polled_at` | |
| `last_seen_active_at` | last time it was in `/internal/cities` | | |

`tracked_city` serves two purposes: a **geocoding cache** (NFR-09) and the **fallback city
list** when subscription-api is down (FR-08). This is *not* a copy of rules — only city keys.

### 4.3 alert-evaluator → `evaluator_db`

| Table `rule_replica` | | Table `triggered_alert` | |
|---|---|---|---|
| `rule_id` PK | id from subscription-api | `alert_id` UUID PK | deterministic (§6.6) |
| `user_id`, `city_key`, `condition_type`, `threshold`, `channel`, `channel_target`, `active` | copied from the event | `rule_id`, `user_id`, `city_key`, `resolved_name`, `condition_type`, `threshold` | copied at firing time |
| `deleted` | tombstone flag (see below) | `actual_value` | |
| `source_version` | last applied `version` | `reading_message_id`, `observed_at`, `triggered_at` | |
| `currently_triggered` | boolean, edge-trigger state | | |
| `updated_at` | time the last event was applied | | |

The **replica** is a local read model built from `RuleChangedEvent`s (Event-Carried State
Transfer). The evaluator never calls subscription-api per reading, so it keeps working while
subscription-api is down. `currently_triggered` is **evaluator-only** data that
subscription-api knows nothing about.

A deleted rule is **not removed** from the replica. It becomes a *tombstone*: `deleted = true`,
`active = false`, `source_version` = the DELETED event's version. Without it, a delayed older
event (e.g. UPDATED v1 arriving after DELETED v2) would find no row, look like a new rule, and bring
the deleted rule back. Cost: one small row per deleted rule.

### 4.4 notifier → `notifier_db`

| Table `notification` | |
|---|---|
| `id` UUID PK | |
| `alert_id` UUID **UNIQUE** | idempotency key |
| `user_id`, `channel`, `target` | |
| `subject`, `body` | what was sent |
| `status` | `SENT` / `FAILED` |
| `attempts`, `last_error` | |
| `created_at`, `sent_at` | |

### 4.5 Who knows what

| Data | Owner (writes) | Others learn it via |
|---|---|---|
| Alert rules | subscription-api | evaluator: `RuleChangedEvent`; poller: REST `/internal/cities` (city keys only) |
| City coordinates | weather-poller | nobody needs them; they are included in the reading for information |
| Readings | weather-poller | evaluator: `WeatherReadingMessage` |
| Trigger state, alerts | alert-evaluator | notifier: `AlertTriggeredMessage` |
| Delivery outcome | notifier | users: `GET /api/notifications` |

## 5. Synchronous vs asynchronous communication

**Rule of thumb used:** *queries that need an answer now* → REST. *Facts that something
happened* → events on RabbitMQ.

| # | From → To | Style | Why this style |
|---|---|---|---|
| 1 | client → gateway → subscription-api | **REST** | User expects immediate validation feedback (201/400/404). |
| 2 | client → gateway → poller / evaluator / notifier (history) | **REST** | Read queries, answer needed now. |
| 3 | weather-poller → subscription-api `GET /internal/cities` | **REST** (+ retry, circuit breaker, fallback) | It is a *query* for the current set ("which cities now?"), asked once per cycle. A failure is tolerable thanks to the local fallback list. It also shows a resilient internal sync call. |
| 4 | weather-poller → Open-Meteo | **REST** (+ retry, circuit breaker) | External API; HTTP is the only option. |
| 5 | subscription-api → alert-evaluator (rule changes) | **Async** `subscription.rules` | The evaluator needs the *full* rule data for every reading. Calling REST per reading would couple the evaluator's availability to subscription-api. Events give it a local replica. |
| 6 | weather-poller → alert-evaluator (readings) | **Async** `weather.readings` | Fire-and-forget fact. Poller should not wait for evaluation. Other consumers (e.g. analytics) can be added without changing the poller. |
| 7 | alert-evaluator → notifier (alerts) | **Async** `weather.alerts` | Delivery is slow and unreliable (SMTP, webhooks). The queue buffers alerts and retries independently. |
| 8 | notifier → webhook / SMTP | Sync (HTTP / SMTP) | External delivery protocols. |

**Why #3 is REST but #5 is async:** the poller only needs a list of city keys once every
10 minutes, and has a sensible fallback. The evaluator needs complete, up-to-date rules on
every message. Two different needs, two different tools.

## 6. Messaging design (RabbitMQ)

### 6.1 Topology

All exchanges are **topic** exchanges, **durable**. All queues are **durable**, non-exclusive,
non-auto-delete, and dead-lettered to `weather.dlx`.

| Exchange | Type | Producer | Routing key(s) | Queue | Binding key | Consumer |
|---|---|---|---|---|---|---|
| `subscription.rules` | topic | subscription-api | `rule.created`, `rule.updated`, `rule.deleted` | `alert-evaluator.rules` | `rule.*` | alert-evaluator |
| `weather.readings` | topic | weather-poller | `reading.<cityKey>` e.g. `reading.berlin` | `alert-evaluator.readings` | `reading.#` | alert-evaluator |
| `weather.alerts` | topic | alert-evaluator | `alert.<channel>.<condition>` e.g. `alert.webhook.temperature_above` | `notifier.alerts` | `alert.#` | notifier |
| `weather.dlx` | direct | RabbitMQ (dead-lettering) | name of the original queue | `<queue>.dlq` ×3 | `<queue name>` | operator (manual) |

**Naming conventions**
- Exchange: `<domain>.<things>` — named after *what is published*, not who consumes it.
- Queue: `<consumer-service>.<things>` — named after *who consumes*, so every service has its
  own queue (needed for pub/sub: two services binding to the same exchange each get a copy).
- Routing key: `<thing>.<qualifiers…>`, lower-case, dot-separated.
- All names are constants in `common/…/MessagingNames.java`, so a typo is a compile error.

**Why topic exchanges?** A topic exchange can behave like fanout (`#`) today and route
selectively tomorrow without changing the producer. Examples: an `email-sender` service could
bind only `alert.email.#`, or a Berlin dashboard could bind `reading.berlin`.

**Who declares what?** Producers declare their exchange. Consumers declare exchange + queue +
binding + DLQ (idempotent declarations via Spring AMQP `Declarables`). To avoid losing the
very first messages before a consumer's queue exists, Docker Compose starts services in
**consumer-first order**: notifier → alert-evaluator → subscription-api & weather-poller (§10).

### 6.2 Message contracts (in `common`)

Messages are Java `record`s serialised as JSON by `Jackson2JsonMessageConverter`.
Consumers use **inferred type** (the `@RabbitListener` parameter type), not the `__TypeId__`
header, so producer and consumer do not depend on each other's class names.

```jsonc
// WeatherReadingMessage   (weather.readings, key reading.berlin)
{
  "messageId": "6f1c…",          // = weather_reading.id, used for idempotency/alertId
  "cityKey": "berlin",
  "resolvedName": "Berlin",
  "latitude": 52.52, "longitude": 13.41,
  "temperatureC": 32.4, "windSpeedKmh": 12.1, "precipitationMm": 0.0, "humidityPct": 41,
  "observedAt": "2026-07-14T13:00:00Z",
  "polledAt":   "2026-07-14T13:04:12Z"
}

// RuleChangedEvent        (subscription.rules, key rule.created|updated|deleted)
{
  "eventId": "a9d2…",
  "type": "UPDATED",             // CREATED | UPDATED | DELETED
  "ruleId": "41b7…",
  "version": 3,                  // JPA @Version at the time of the change
  "userId": "alice",
  "cityKey": "berlin",
  "condition": "TEMPERATURE_ABOVE",
  "threshold": 30.0,
  "channel": "WEBHOOK",
  "channelTarget": "http://wiremock:8080/hook",
  "active": true,
  "occurredAt": "2026-07-14T12:00:00Z"
}                                // for DELETED only eventId/type/ruleId/version/occurredAt are required

// AlertTriggeredMessage   (weather.alerts, key alert.webhook.temperature_above)
{
  "alertId": "c3e0…",            // deterministic, see 6.6
  "ruleId": "41b7…", "userId": "alice",
  "cityKey": "berlin", "resolvedName": "Berlin",
  "condition": "TEMPERATURE_ABOVE", "threshold": 30.0, "actualValue": 32.4,
  "channel": "WEBHOOK", "channelTarget": "http://wiremock:8080/hook",
  "observedAt": "2026-07-14T13:00:00Z",
  "triggeredAt": "2026-07-14T13:04:13Z"
}
```

**Why the alert carries `channel` and `channelTarget`:** the notifier has no rule data and
must not query another service's database. The alert is self-contained (event-carried state).

**Contract evolution:** fields are only ever *added*; consumers are configured with
`FAIL_ON_UNKNOWN_PROPERTIES = false`, so an older consumer ignores new fields.

### 6.3 Headers

| Header | Set by | Purpose |
|---|---|---|
| `x-correlation-id` | every producer (copied from MDC) | Trace one request/poll cycle across services. |
| `content-type: application/json` | converter | |
| `delivery-mode: 2` (persistent) | `RabbitTemplate` default | Survives a broker restart. |

### 6.4 Producer guarantees
- **Publisher confirms** (`publisher-confirm-type: correlated`) and **returns**
  (`mandatory: true`): the producer learns if the broker did not accept a message, or could
  not route it to any queue, and logs an error.

### 6.5 Consumer guarantees, retry, dead-lettering
- Acknowledge mode `AUTO`: Spring acks after the listener method returns normally.
- On exception: **stateless retry interceptor**, 3 attempts, exponential back-off
  (wait 1 s, then 2 s; multiplier 2, capped at 4 s). Then `RejectAndDontRequeueRecoverer` rejects the message → RabbitMQ
  dead-letters it to `weather.dlx` → `<queue>.dlq`.
- **Why not requeue forever?** A "poison" message (for example one that cannot be
  deserialised) would loop forever and block the queue.
- **Concurrency:** `alert-evaluator.rules` uses 1 consumer, so events arrive in order. The
  others use 1 by default (configurable). The `version` check (§6.6) makes the rules queue
  safe even if ordering is lost.

### 6.6 Idempotency and ordering (why duplicates are harmless)

RabbitMQ is **at-least-once**: after a crash or retry, a message may be delivered twice.

| Consumer | Duplicate protection |
|---|---|
| `RuleEventConsumer` | Applies an event only if `event.version > replica.sourceVersion`. Duplicates and stale (out-of-order) events are ignored. Versions: create = 0, each update +1, **delete = last version + 1** (so a delete is never mistaken for a stale event). |
| `ReadingConsumer` | Edge trigger: once `currentlyTriggered = true` is committed, re-processing the same reading does not fire again. If the first attempt published the alert but the DB commit failed, the retry fires again **with the same `alertId`**, because `alertId = UUID.nameUUIDFromBytes(ruleId + ":" + readingMessageId)`. `AlertPublisher` publishes **inside** the evaluation transaction and waits for the broker's confirm; no confirm → exception → rollback → retry. So the possible failure is a duplicate alert (harmless), never a lost one. |
| `AlertConsumer` | `notification.alert_id` is UNIQUE. If a `SENT` notification exists → skip. |

So the pipeline is **at-least-once end to end, effectively-once at the user**, except for one
narrow crash window in the notifier (§13, item 9).

## 7. REST APIs

### 7.1 Gateway routes (port 8080, the only port published to the host for APIs)

| Path | Target | Notes |
|---|---|---|
| `/api/rules/**` | `http://subscription-api:8081` | CRUD |
| `/api/readings/**` | `http://weather-poller:8082` | read-only |
| `/api/alerts/**` | `http://alert-evaluator:8083` | read-only |
| `/api/notifications/**` | `http://notifier:8084` | read-only |
| `/internal/**` | **not routed** | internal endpoints are unreachable from outside |

Target URLs come from configuration (`gateway.services.*`), so the same image works in
Compose, in tests and locally.

- A service that cannot be reached (down, restarting, timeout) → **503** `application/problem+json`
  with the `correlationId`, instead of a bare 500. Internal host names are not revealed.
- The gateway calls the services over plain **HTTP/1.1** (`spring.http.client.factory: simple`).
  The default JDK client first tries an HTTP/2 upgrade, which some servers mishandle; inside our own
  network HTTP/2 brings nothing.
- Status, headers (e.g. the relative `Location`) and bodies of the services pass through unchanged.

### 7.2 subscription-api

| Method & path | Body | Success | Errors |
|---|---|---|---|
| `POST /api/rules` | `CreateRuleRequest` | 201 + `Location` + `RuleResponse` | 400 |
| `GET /api/rules?userId={u}` | — | 200 `RuleResponse[]` | 400 if `userId` missing |
| `GET /api/rules/{id}` | — | 200 | 404 |
| `PUT /api/rules/{id}` | `UpdateRuleRequest` | 200 | 400, 404, 409 (optimistic lock conflict) |
| `DELETE /api/rules/{id}` | — | 204 | 404 |
| `GET /internal/cities` | — | 200 `["berlin","yerevan"]` (distinct `city_key` of active rules) | — |

```jsonc
// CreateRuleRequest / UpdateRuleRequest (Update also has "active")
{ "userId": "alice", "city": "Berlin", "condition": "TEMPERATURE_ABOVE",
  "threshold": 30.0, "channel": "WEBHOOK", "channelTarget": "https://example.org/hook" }
```

### 7.3 Error model
All services use Spring's built-in **RFC 7807 `ProblemDetail`**
(`application/problem+json`), with an extra `errors` map for validation failures and the
`correlationId`.

## 8. External integration: Open-Meteo

| | Geocoding | Current weather |
|---|---|---|
| URL | `https://geocoding-api.open-meteo.com/v1/search?name={city}&count=1&language=en&format=json` | `https://api.open-meteo.com/v1/forecast?latitude={lat}&longitude={lon}&current=temperature_2m,relative_humidity_2m,precipitation,wind_speed_10m&timezone=UTC` |
| Used fields | `results[0].name, latitude, longitude, country_code` | `current.time, temperature_2m, relative_humidity_2m, precipitation, wind_speed_10m` |
| Called | Once per new city (cached in `tracked_city`) | Once per city per cycle |

- **Client:** Spring `RestClient` with connect timeout 2 s, read timeout 5 s.
- **Base URLs are configurable** (`openmeteo.forecast-base-url`, `openmeteo.geocoding-base-url`)
  so tests can point them at WireMock.
- **Adapter:** Open-Meteo JSON (`OpenMeteoForecastResponse`) is mapped to our own
  `WeatherSnapshot`. Nothing outside the adapter package knows Open-Meteo's field names.
- **Resilience (Resilience4j, programmatic, in `ResilientWeatherProvider`):**
  - *Retry:* 3 attempts, 500 ms wait, exponential ×2, only for IO errors / 5xx / 429.
  - *Circuit breaker:* sliding window of 10 calls, opens at 50 % failures once at least 5 calls
    were recorded (Resilience4j's default minimum of 100 would never be reached), stays open 60 s,
    then allows 3 trial calls (half-open). Only transient errors are recorded.
  - Order: **CircuitBreaker( Retry( call ) )**: the breaker counts *one* failure per
    exhausted retry sequence, not three.
- Same resilience setup for `SubscriptionApiClient` (instance name `subscriptionApi`), with a
  **fallback** to `tracked_city`.
- **Geocoding has no retry/breaker:** it is called at most once per city; on an error the city is
  simply tried again next cycle. "No such place" is cached as `geocoding_failed`.
- **Our correlation id is not sent to Open-Meteo**, only to subscription-api.
- **Fair use:** 10-minute interval × 50 cities = 7 200 calls/day < 10 000.

## 9. Cross-cutting concerns

| Concern | Decision |
|---|---|
| **Correlation id** | Gateway adds `X-Correlation-Id` (UUID) if absent. Each service puts it into SLF4J **MDC**, propagates it on outgoing `RestClient` calls (interceptor) and AMQP messages (header). The poller creates a fresh id per poll cycle. Log pattern includes `%X{correlationId}`. |
| **Health** | Spring Boot Actuator `/actuator/health` (includes DB and RabbitMQ health). Used by Compose `healthcheck`. |
| **Configuration** | `application.yml` + environment variables in Compose (`SPRING_DATASOURCE_URL`, `SPRING_RABBITMQ_HOST`, …). Profiles: default (Docker), `test`. |
| **Schema** | **Flyway** migrations per service (`db/migration/V1__init.sql`), `spring.jpa.hibernate.ddl-auto=validate`. Explicit, reviewable SQL instead of Hibernate guessing. |
| **Validation** | Jakarta Bean Validation on request records + custom `@ValidChannelTarget` class-level constraint. |
| **Time** | All timestamps `Instant` (UTC). A `Clock` bean is injected so tests can fix the time. |
| **Security** | Out of scope. Only the gateway is published to the host; `/internal/**` is not routed. |

## 10. Deployment (Docker Compose)

See `uml/component-deployment.md` for the diagram.

| Container | Image | Host port | Depends on (healthy) |
|---|---|---|---|
| `rabbitmq` | `rabbitmq:4-management` | 15672 (UI) | — |
| `subscription-db`, `poller-db`, `evaluator-db`, `notifier-db` | `postgres:16-alpine` | — | — |
| `mailpit` | `axllent/mailpit` | 8025 (UI) | — |
| `notifier` | built from repo | — | rabbitmq, notifier-db, mailpit |
| `alert-evaluator` | built from repo | — | rabbitmq, evaluator-db, **notifier** |
| `subscription-api` | built from repo | — | rabbitmq, subscription-db, **alert-evaluator** |
| `weather-poller` | built from repo | — | rabbitmq, poller-db, **alert-evaluator**, subscription-api |
| `gateway` | built from repo | **8080** | all four services |

**Start-up order is consumer-first** so that every queue exists before anyone publishes into
its exchange (§6.1).

**One parametrised Dockerfile** (`ARG MODULE`) builds any module in two stages:
`maven:3.9-eclipse-temurin-21` (build) → `eclipse-temurin:21-jre` (run). Less duplication
than five near-identical Dockerfiles.

## 11. Testing strategy

| Level | Tools | What | Where |
|---|---|---|---|
| **Unit** | JUnit 5, Mockito, AssertJ | Strategies (boundaries: equal to threshold does *not* fire), registry completeness, factory, formatter, adapter mapping, edge-trigger logic in `RuleEvaluationService`, `alertId` determinism, replica version check, consumer template flow, idempotency hook, controller validation (`@WebMvcTest`). | each module `src/test` |
| **Integration** | Spring Boot Test, **Testcontainers** (PostgreSQL, RabbitMQ) with `@ServiceConnection`, **WireMock** for Open-Meteo, `MockRestServiceServer` | Repositories + Flyway on real Postgres; publish → consume round trip on real RabbitMQ; retry → DLQ; adapter against recorded Open-Meteo JSON; circuit-breaker opening. | each module, `*IT.java` (Maven Failsafe) |
| **Acceptance (E2E)** | **Cucumber** (JUnit Platform engine), Testcontainers `ComposeContainer`, WireMock container, Awaitility, `RestClient` | Feature files from `use-cases.md` §3, executed against the **whole system** via the gateway. Open-Meteo is replaced by WireMock (deterministic weather). Webhook target is also WireMock, so we can assert "webhook received". Poll interval set to 2 s. | `acceptance-tests` module |

**Why stub Open-Meteo in acceptance tests?** Real weather is not deterministic; "it is 32 °C
in Berlin" cannot be arranged. A real-API contract test (`OpenMeteoContractIT` in weather-poller,
tagged `external`) checks that the real response still matches our adapters. It needs the Internet,
so it runs only on request: `-Dexternal=true` (command in `docs/steps/step-7-acceptance-tests.md`).

**How the acceptance tests run** (details in `docs/steps/step-7-acceptance-tests.md`):

- Only with the Maven profile `acceptance` (`mvn -B verify -Pacceptance -pl acceptance-tests -am`):
  building and starting the whole stack takes minutes. A plain `mvn verify` compiles them and skips them.
  Without Docker, the profile fails with a clear message instead of reporting "0 tests, all green".
- `acceptance-tests/docker-compose.acceptance.yml` is layered on top of `docker-compose.yml`
  (WireMock, `POLLER_INTERVAL=PT2S`, random host ports, own network name). The stack starts **once** for all
  scenarios.
- Scenarios stay independent through **unique user ids** ("alice" becomes "alice-3f9c2a1b"), per-user
  webhook paths, WireMock reset before each scenario, and rule deletion after it.
- Feature files run in **lexical order**; `03-resilience` is last because the outage it simulates opens the
  poller's circuit breaker for 60 s.

## 12. Architecture Decision Records (short)

| ADR | Decision | Why | Rejected alternatives |
|---|---|---|---|
| 01 | **Spring Cloud Gateway Server MVC** (servlet-based) with routes in Java (`GatewayRoutesConfig`). | Real gateway product, same blocking/servlet model as the other services (no reactive WebFlux to learn), routes are explicit Java code. | *Reactive Spring Cloud Gateway:* adds Reactor/WebFlux concepts. *Hand-written proxy:* must reimplement header/body/status forwarding. |
| 02 | **RabbitMQ topic exchanges**, one queue per consumer service. | Pub/sub semantics plus selective routing; per-consumer queues allow independent scaling and fan-out. | Fanout (no selective routing), direct (rigid), Kafka (heavier, not required). |
| 03 | **Event-carried rule replica** in alert-evaluator. | Evaluator independent of subscription-api's availability; no REST call per reading. | REST lookup per reading (tight runtime coupling), shared DB (forbidden). |
| 04 | **REST `/internal/cities`** for the poller. | Simple query once per cycle; demonstrates resilient sync call with fallback. | Poller also consuming rule events (a second replica just for a list of city keys). |
| 05 | **Edge-triggered** alerts. | Prevents notification spam during long-lasting conditions. | Cooldown timer (arbitrary duration), fire on every reading (spam). |
| 06 | **Deterministic `alertId`** + idempotent notifier. | Makes retries and duplicates harmless without distributed transactions. | Random id (duplicates not detectable), XA transactions (not supported by RabbitMQ). |
| 07 | **Separate PostgreSQL container per service.** | Unambiguous database-per-service; independent lifecycle. | One server with 4 schemas (cheaper, but weaker isolation and easy to cheat). |
| 08 | **Flyway** for schema. | Versioned, reviewable SQL; `validate` catches entity/table mismatch at start-up. | `ddl-auto=update` (unpredictable, not used in production). |
| 09 | **Resilience4j** (programmatic API inside a decorator class). | Standard library for Spring Boot 3. Programmatic use keeps the pattern visible as an explicit class. | Spring Retry (no circuit breaker), annotations only (pattern hidden). |
| 10 | **Mailpit** as SMTP server. | E-mail channel is real SMTP but nothing leaves the laptop; web UI to show the grader. | Real SMTP (credentials needed), fake e-mail channel (not a real test). |
| 11 | **Separate `acceptance-tests` module.** | E2E tests depend on the whole system, not on one service. Keeps service test suites fast. | Cucumber inside one service (wrong ownership). |

**Stack additions beyond the brief** (for your approval): Resilience4j, Flyway, WireMock,
Awaitility, Mailpit, Spring Boot Actuator. Each is small and justified above.

## 13. Known limitations & future work

1. **Dual write in subscription-api.** The rule is committed, then the event is published
   (`@TransactionalEventListener(AFTER_COMMIT)`). If RabbitMQ is down at that moment, the
   event is lost and the evaluator's replica is stale. *Fix:* **Transactional Outbox**: write the
   event to an `outbox` table in the same transaction; a relay publishes it later.
2. **No authentication.** *Fix:* OAuth2 resource server / JWT validation at the gateway, `userId`
   taken from the token.
3. **City ambiguity** (first geocoding match). *Fix:* optional `countryCode` on rules.
4. **DLQ replay is manual.** *Fix:* an admin endpoint that moves messages back.
5. **Single poller instance.** Two instances would poll twice. *Fix:* ShedLock or leader election.
6. **Batch polling.** Open-Meteo accepts comma-separated coordinates. One call per cycle would
   reduce API usage, at the cost of per-city fault isolation.
7. **No retention policy.** `weather_reading` (poller) and `triggered_alert` (evaluator) grow
   forever (about 7 200 readings/day for 50 cities). *Fix:* a scheduled cleanup of rows older than N days.
8. **Webhook targets are not restricted (SSRF).** A user could register an internal URL
   (e.g. `http://subscription-api:8081/...`) and the notifier would POST to it from inside the
   network. *Fix:* allow-list of hosts, or block private address ranges before sending.
9. **Delivery is at-least-once at the receiver.** If the notifier dies after `send` but before
   saving `SENT`, the alert is sent again on redelivery. Closing that gap would need a transaction
   with the external receiver. Receivers can de-duplicate by `alert.alertId`.
