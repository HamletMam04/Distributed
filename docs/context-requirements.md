# Weather Alert System — Context & Requirements

> Part 2 of the university final project. Independent of Part 1.
> Status: **Step 1 — design only.** No code exists yet.

---

## 1. Purpose

Users register **alert rules** such as *"tell me when the temperature in Berlin goes above 30 °C"*.
The system periodically fetches real weather data from the public **Open-Meteo** API, checks
every active rule against the fresh data, and **notifies** the rule owner through the channel
they chose (console log, HTTP webhook, or e-mail).

The project's second purpose is educational: to demonstrate a **distributed, message-driven
architecture** with independently deployable services, each owning its own data, and with at
least seven explicit design patterns.

## 2. Problem statement

Checking the weather manually for extreme conditions is tedious, and generic weather apps do
not let a user define *their own* thresholds per city. The system must:

1. Let users manage their own rules through a REST API (synchronous, immediate feedback).
2. Poll an external API on a timer, independent of any user activity.
3. Evaluate many rules against each new reading.
4. Deliver notifications reliably, even if a delivery channel is temporarily down.

These four activities have very different **rhythms** (request-driven, timer-driven,
event-driven) and **failure modes** (external API outage, SMTP outage, webhook outage). That
difference is the main reason the system is split into services (see `architecture.md` §2).

## 3. System context

```mermaid
flowchart LR
    user(["User / API client<br/>(curl, Postman, Cucumber tests)"])
    om["Open-Meteo<br/>Forecast API + Geocoding API<br/>(public, no key)"]
    hook["User's webhook endpoint<br/>(any HTTP server)"]
    smtp["SMTP server<br/>(Mailpit in Docker)"]
    ops(["Operator<br/>(RabbitMQ UI, logs)"])

    subgraph WAS["Weather Alert System"]
        direction LR
        sys["gateway · subscription-api · weather-poller<br/>alert-evaluator · notifier<br/>+ RabbitMQ + 4 PostgreSQL databases"]
    end

    user -- "REST/JSON via gateway" --> WAS
    WAS -- "HTTPS GET current weather / geocode" --> om
    WAS -- "HTTP POST alert JSON" --> hook
    WAS -- "SMTP" --> smtp
    ops -. "monitors queues, DLQs" .-> WAS
```

## 4. Stakeholders and actors

| Actor | Type | Interest |
|---|---|---|
| **User** (rule owner) | Human, primary | Create/read/update/delete own alert rules; receive alerts; view alert & notification history. |
| **Scheduler** | Time (system actor) | Triggers a weather poll every N minutes. |
| **Open-Meteo** | External system | Supplies geocoding (city → lat/lon) and current weather. |
| **Notification recipient** | External system | Webhook endpoint or mailbox receiving alerts. |
| **Operator** | Human, secondary | Runs `docker compose`, inspects RabbitMQ queues, dead-letter queues and logs. |
| **Lecturer / grader** | Human | Verifies the hard requirements (patterns, tests, distribution). |

## 5. Scope

### In scope
- CRUD of alert rules (REST, JSON).
- Five conditions: `TEMPERATURE_ABOVE`, `TEMPERATURE_BELOW`, `WIND_SPEED_ABOVE`,
  `PRECIPITATION_ABOVE`, `HUMIDITY_ABOVE`.
- Three channels: `CONSOLE`, `WEBHOOK`, `EMAIL`.
- Scheduled polling of Open-Meteo for every city that has at least one active rule.
- Asynchronous pipeline over RabbitMQ: reading → evaluation → alert → notification.
- Read-only history endpoints (latest readings, triggered alerts, notifications).
- Local deployment with Docker Compose.
- Unit, integration and Cucumber acceptance tests.

### Out of scope (deliberately)
- **Authentication/authorisation.** A rule simply carries a `userId` string. Adding OAuth2/JWT
  at the gateway is listed as future work (`architecture.md` §13).
- Weather forecasts (only *current* conditions are evaluated).
- A graphical front-end.
- Production hardening (Kubernetes, TLS, secrets management, horizontal auto-scaling).
- SMS / push notifications.

## 6. Functional requirements

| ID | Requirement | Service |
|---|---|---|
| FR-01 | A user can **create** an alert rule with `userId`, `city`, `condition`, `threshold`, `channel`, `channelTarget`. | subscription-api |
| FR-02 | A user can **list** their rules (`?userId=`) and **get** one rule by id. | subscription-api |
| FR-03 | A user can **update** a rule (all fields, including `active`). | subscription-api |
| FR-04 | A user can **delete** a rule. | subscription-api |
| FR-05 | Input is validated: city not blank, threshold numeric, `channelTarget` must be a valid URL for `WEBHOOK` and a valid e-mail for `EMAIL`. Errors are returned as RFC 7807 `ProblemDetail` (HTTP 400/404). | subscription-api |
| FR-06 | Every rule change is **published as an event** so other services can react without querying subscription-api's database. | subscription-api |
| FR-07 | Every *N* minutes (default 10, configurable) the poller obtains the set of **active cities**, geocodes unknown cities once (cached), fetches **current weather** from Open-Meteo, stores the reading and **publishes** it. | weather-poller |
| FR-08 | If subscription-api is unreachable, the poller falls back to the **last known** city list stored in its own database. | weather-poller |
| FR-09 | For every reading, the evaluator checks every **active rule for that city** using the rule's condition and threshold. | alert-evaluator |
| FR-10 | Alerts are **edge-triggered**: a rule fires once when its condition changes from *not met* to *met*; it re-arms when the condition is no longer met. (Prevents an alert every 10 minutes during a long heat wave.) | alert-evaluator |
| FR-11 | Every triggered alert is stored and **published**. | alert-evaluator |
| FR-12 | The notifier delivers each alert through the rule's channel and records the outcome (`SENT` / `FAILED`). | notifier |
| FR-13 | A duplicate alert message (same `alertId`) is **never delivered twice**. | notifier |
| FR-14 | All external REST calls enter through **one gateway** at port 8080. | gateway |
| FR-15 | Users can read history: latest readings per city, triggered alerts per user, notifications per user. | poller / evaluator / notifier |

## 7. Non-functional requirements

| ID | Category | Requirement |
|---|---|---|
| NFR-01 | Data ownership | Each service owns its database; no service reads another service's tables. |
| NFR-02 | Resilience | An Open-Meteo outage must not crash the poller nor affect rule CRUD. Calls use retry + circuit breaker. |
| NFR-03 | Reliability | Messages are durable (durable exchanges/queues, persistent delivery). Delivery is **at-least-once**; consumers are idempotent. A message that keeps failing ends in a **dead-letter queue** instead of being lost or looping forever. |
| NFR-04 | Latency | From reading published to notification sent: < 5 s under normal load (local Docker). |
| NFR-05 | Traceability | A `X-Correlation-Id` travels from the gateway / poll cycle through all REST calls and AMQP headers and appears in every log line (MDC). |
| NFR-06 | Operability | Each service exposes `/actuator/health`; Docker Compose uses it for start-up ordering. |
| NFR-07 | Portability | Whole system starts with one command: `docker compose up --build`. |
| NFR-08 | Testability | Business logic (strategies, factory, adapter mapping, edge-trigger logic) is unit-testable without Spring or Docker. |
| NFR-09 | Fair use | Respect Open-Meteo's free tier (≤ 10 000 calls/day): geocoding is cached; 10-minute poll interval. |
| NFR-10 | Maintainability | Adding a new condition or channel requires **one new class** and no change to existing classes (Open/Closed via Strategy / Factory). |

## 8. Constraints (course hard requirements) and where they are met

| ID | Constraint | Satisfied by |
|---|---|---|
| C-01 | Java 21, Spring Boot 3, Maven multi-module | Root `pom.xml` + 6 modules + acceptance-tests module (README). |
| C-02 | ≥ 1 public API call | Open-Meteo Forecast + Geocoding (weather-poller). |
| C-03 | ≥ 1 own REST API | subscription-api (`/api/rules`), plus read APIs in other services. |
| C-04 | Message broker | RabbitMQ, 3 topic exchanges, 1 dead-letter exchange (`architecture.md` §6). |
| C-05 | ≥ 7 design patterns as explicit classes | 9 core + 3 bonus patterns (`design-patterns.md`). |
| C-06 | Database per service, no shared DB | 4 separate PostgreSQL containers (`architecture.md` §4). |
| C-07 | Unit tests + Cucumber acceptance tests | JUnit 5 + Mockito per module; Cucumber in `acceptance-tests` (`architecture.md` §11). |
| C-08 | Spring AMQP, Spring Data JPA, RestClient, Docker Compose, Testcontainers | See `architecture.md` §9–11. |

## 9. Assumptions

- A city name maps to the **first** Open-Meteo geocoding result (e.g. "Paris" → Paris, France).
  Disambiguation by country is future work.
- City matching is case-insensitive: `"berlin"`, `" Berlin "` → city key `berlin`.
- Units are Open-Meteo defaults: temperature **°C**, wind speed **km/h** (10 m), precipitation
  **mm** (current interval), relative humidity **%**.
- Open-Meteo updates "current" values every 15 minutes, so polling faster than ~10 minutes
  gives no new information.
- E-mail is delivered to **Mailpit**, a local SMTP sink with a web UI — no real mail is sent.

## 10. Glossary

| Term | Meaning |
|---|---|
| **Alert rule** | `(userId, city, condition, threshold, channel, channelTarget, active)` owned by subscription-api. |
| **City key** | Normalised city name (trimmed, lower-case) used to match readings to rules. |
| **Reading** | One snapshot of current weather for one city at one time. |
| **Alert** | The fact that a rule's condition became true for a reading. |
| **Notification** | One delivery attempt of an alert through a channel. |
| **Rule replica** | alert-evaluator's own read-only copy of a rule, kept up to date by rule events. |
| **DLQ** | Dead-letter queue: where RabbitMQ puts messages that failed all retries. |
| **Edge-triggered** | Fires on the transition false → true, not on every reading while true. |
