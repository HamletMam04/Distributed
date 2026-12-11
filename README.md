# Weather Alert System (distributed)

University final project — Part 2. A small **event-driven microservice system**: users define
weather alert rules ("Berlin, temperature above 30 °C, notify my webhook"). A poller fetches
real data from the public **Open-Meteo** API, an evaluator checks the rules, and a notifier
delivers alerts by console, webhook or e-mail.

> **Status: Step 3 — alert-evaluator implemented.**
> Implemented: root POM, `common`, `subscription-api`, `alert-evaluator`, `docker/Dockerfile`,
> `docker-compose.yml` (RabbitMQ + subscription-api + alert-evaluator, each with its own Postgres).
> Still planned: weather-poller, notifier, gateway, acceptance tests.
> Code walkthroughs: [Step 2](docs/steps/step-2-foundation.md), [Step 3](docs/steps/step-3-alert-evaluator.md).

### What runs today (Step 3)

```bash
mvn verify                       # 95 unit tests; 8 integration tests (skipped automatically without Docker)
docker compose up --build        # RabbitMQ, subscription-api (:8081), alert-evaluator (:8083), 2 Postgres

curl -i -X POST localhost:8081/api/rules -H 'Content-Type: application/json' -d '{
  "userId":"alice","city":"Berlin","condition":"TEMPERATURE_ABOVE",
  "threshold":30,"channel":"CONSOLE"}'
curl 'localhost:8081/api/rules?userId=alice'
curl 'localhost:8083/api/alerts?userId=alice'
```
Until the gateway exists, both services are published directly (8081, 8083).
The rule event now reaches queue `alert-evaluator.rules`, and the evaluator stores a replica.
Until the weather-poller exists, a reading can be published by hand in the RabbitMQ UI
(http://localhost:15672, login `weather` / `weather`): exchange `weather.readings`, routing key
`reading.berlin`, property `content_type = application/json`, payload for example
`{"messageId":"6f1c0000-0000-0000-0000-000000000001","cityKey":"berlin","resolvedName":"Berlin","latitude":52.52,"longitude":13.41,"temperatureC":32.4,"windSpeedKmh":10,"precipitationMm":0,"humidityPct":40,"observedAt":"2026-07-14T13:00:00Z","polledAt":"2026-07-14T13:04:00Z"}`.
The alert is then listed by `GET /api/alerts`. It is logged as "not routed" until the notifier's queue exists.

## Documentation

| Document | Contents |
|---|---|
| [docs/context-requirements.md](docs/context-requirements.md) | Context, scope, functional & non-functional requirements, constraints |
| [docs/use-cases.md](docs/use-cases.md) | Use-case diagram, 9 use cases, planned Cucumber scenarios |
| [docs/architecture.md](docs/architecture.md) | Service boundaries, data ownership, why distributed, REST vs RabbitMQ, exchange/queue names, ADRs |
| [docs/design-patterns.md](docs/design-patterns.md) | 9 core + 3 bonus patterns: where and why |
| [docs/uml/component-deployment.md](docs/uml/component-deployment.md) | Component and Docker deployment diagrams |
| [docs/uml/sequence-reading-to-notification.md](docs/uml/sequence-reading-to-notification.md) | Rule creation, reading → alert → notification, failure paths |
| `docs/uml/class-*.md` | One class diagram per module |
| [docs/prompts.md](docs/prompts.md) | Log of AI prompts used |

## Architecture at a glance

```mermaid
flowchart LR
    client(["Client"]) -->|REST| gw["gateway :8080"]
    gw --> sub["subscription-api"]
    gw --> pol["weather-poller"]
    gw --> eva["alert-evaluator"]
    gw --> notif["notifier"]
    pol -->|"REST /internal/cities"| sub
    pol -->|HTTPS| om["Open-Meteo"]
    sub -.->|"subscription.rules"| mq{{RabbitMQ}}
    pol -.->|"weather.readings"| mq
    mq -.-> eva
    eva -.->|"weather.alerts"| mq
    mq -.-> notif
    notif --> out["console / webhook / Mailpit"]
    sub --- db1[("subscription_db")]
    pol --- db2[("poller_db")]
    eva --- db3[("evaluator_db")]
    notif --- db4[("notifier_db")]
```

Solid arrows = synchronous (HTTP). Dashed = asynchronous (RabbitMQ).

## Tech stack

| Area | Choice |
|---|---|
| Language / runtime | Java 21 |
| Framework | Spring Boot 3.5.x (Web, Data JPA, AMQP, Validation, Actuator, Mail) |
| Gateway | Spring Cloud Gateway Server MVC (Spring Cloud 2025.0.x) |
| Broker | RabbitMQ 4 (management image) |
| Databases | PostgreSQL 16, one container per service, Flyway migrations |
| HTTP client | Spring `RestClient` |
| Resilience | Resilience4j (retry, circuit breaker) |
| Build | Maven multi-module |
| Tests | JUnit 5, Mockito, AssertJ, Testcontainers, WireMock, Awaitility, Cucumber |
| Local e-mail | Mailpit (SMTP sink with web UI) |

## Planned module structure

```
weather-alert-system/
├── pom.xml                         # parent: packaging=pom, Spring Boot parent, BOMs (Spring Cloud, Testcontainers), <modules>
├── common/                         # plain jar: message records, enums, MessagingNames, AbstractMessageConsumer
│   └── src/main/java/com/weatheralert/common/{message,messaging}/
├── gateway/                        # Spring Cloud Gateway Server MVC, routes in Java
├── subscription-api/               # REST CRUD for alert rules  → subscription_db
│   └── src/main/resources/db/migration/V1__init.sql
├── weather-poller/                 # @Scheduled Open-Meteo polling → poller_db
├── alert-evaluator/                # rule replica, strategies, edge trigger → evaluator_db
├── notifier/                       # channel factory, delivery, idempotency → notifier_db
├── acceptance-tests/               # Cucumber E2E against docker compose (+ WireMock)
│   └── src/test/resources/features/*.feature
├── docker/
│   └── Dockerfile                  # one multi-stage Dockerfile, ARG MODULE
├── docker-compose.yml              # full system
├── docker-compose.test.yml         # overrides for acceptance tests (WireMock, fast polling)
└── docs/
```

Each service module has the same internal layout: `web/`, `service/`, `domain/` or
`persistence/`, `messaging/`, `config/` (details in the class diagrams).

**Module dependencies:** every service depends on `common` (and nothing else of ours).
`acceptance-tests` depends on `common` only for the message enums. Services never depend on
each other at compile time.

## How Docker Compose will run it

```bash
# build all images and start everything (consumer-first start order is handled by depends_on + healthchecks)
docker compose up --build

# stop and delete containers + volumes
docker compose down -v
```

| What | URL |
|---|---|
| API (gateway) | http://localhost:8080 |
| RabbitMQ management | http://localhost:15672 (guest / guest) |
| Mailpit (e-mails) | http://localhost:8025 |

Start-up order: `rabbitmq`, the 4 databases, `mailpit` → `notifier` → `alert-evaluator` →
`subscription-api` → `weather-poller` → `gateway`. Consumers start first so their queues
exist before anything is published (see architecture §6.1 and §10).

### Planned try-it-out

```bash
# 1. create a rule (threshold low enough to fire immediately)
curl -X POST localhost:8080/api/rules -H 'Content-Type: application/json' -d '{
  "userId":"alice","city":"Berlin","condition":"TEMPERATURE_ABOVE",
  "threshold":-50,"channel":"EMAIL","channelTarget":"alice@example.org"}'

# 2. wait for the next poll (POLLER_INTERVAL, default PT10M; set e.g. PT30S in .env for a demo)

# 3. look at the results
curl 'localhost:8080/api/readings/latest?city=berlin'
curl 'localhost:8080/api/alerts?userId=alice'
curl 'localhost:8080/api/notifications?userId=alice'
# and open http://localhost:8025 to see the e-mail
```

## Testing (planned)

```bash
mvn test                               # unit tests (all modules, no Docker needed)
mvn verify                             # + integration tests (*IT, Testcontainers: Postgres, RabbitMQ, WireMock)
mvn verify -pl acceptance-tests -am    # Cucumber E2E: starts docker compose + WireMock, runs features
```

See architecture §11 for what each level covers.

## Requirements checklist

| Requirement | Where |
|---|---|
| ≥ 1 public API | Open-Meteo forecast + geocoding (weather-poller) |
| ≥ 1 own REST API | subscription-api `/api/rules` |
| Message broker | RabbitMQ: `subscription.rules`, `weather.readings`, `weather.alerts`, `weather.dlx` |
| ≥ 7 design patterns | 9 core + 3 bonus, see [design-patterns.md](docs/design-patterns.md) |
| Database per service | 4 PostgreSQL containers |
| Unit + acceptance tests | JUnit/Mockito per module + Cucumber module |
