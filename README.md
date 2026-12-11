# Weather Alert System (distributed)

University final project — Part 2. A small **event-driven microservice system**: users define
weather alert rules ("Berlin, temperature above 30 °C, notify my webhook"). A poller fetches
real data from the public **Open-Meteo** API, an evaluator checks the rules, and a notifier
delivers alerts by console, webhook or e-mail.

> **Status: Step 7 — Cucumber acceptance tests written. All modules are implemented.**
> Implemented: root POM, `common`, `gateway`, `subscription-api`, `weather-poller`, `alert-evaluator`,
> `notifier`, `acceptance-tests`, `docker/Dockerfile`, `docker-compose.yml`.
> Not yet done: a first real run with Docker (`docker compose up`, the integration tests and the acceptance
> tests have not run on the development machine, which has no Docker), and final polish.
> Code walkthroughs: [Step 2](docs/steps/step-2-foundation.md), [Step 3](docs/steps/step-3-alert-evaluator.md),
> [Step 4](docs/steps/step-4-weather-poller.md), [Step 5](docs/steps/step-5-notifier.md),
> [Step 6](docs/steps/step-6-gateway.md), [Step 7](docs/steps/step-7-acceptance-tests.md).

### Run it

```bash
mvn verify                       # 170 unit tests; 13 integration tests (skipped automatically without Docker)
mvn -B verify -Pacceptance -pl acceptance-tests -am   # 6 Cucumber scenarios against the whole stack (needs Docker)
POLLER_INTERVAL=PT1M docker compose up --build   # poll every minute for a demo (default PT10M)
```

| URL | What |
|---|---|
| http://localhost:8080 | **The API** (gateway). The only API port on the host. |
| http://localhost:8025 | Mailpit: e-mails sent by the notifier |
| http://localhost:15672 | RabbitMQ UI (login `weather` / `weather`): exchanges, queues, DLQs |

### Demo

```bash
# 1. A rule that fires on the next real reading (-50 °C), notified by e-mail:
curl -i -X POST localhost:8080/api/rules -H 'Content-Type: application/json' -d '{
  "userId":"alice","city":"Berlin","condition":"TEMPERATURE_ABOVE",
  "threshold":-50,"channel":"EMAIL","channelTarget":"alice@example.org"}'
#    → 201, Location: /api/rules/{id}, X-Correlation-Id: <id>

# 2. After the next poll cycle (≤ 1 minute with POLLER_INTERVAL=PT1M):
curl 'localhost:8080/api/readings/latest?city=Berlin'
curl 'localhost:8080/api/alerts?userId=alice'
curl 'localhost:8080/api/notifications?userId=alice'
#    → the e-mail is in Mailpit: http://localhost:8025

# 3. Internal endpoints are not reachable from outside:
curl -i localhost:8080/internal/cities      # → 404
```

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
│   ├── docker-compose.acceptance.yml   # overrides for the tests (WireMock, fast polling, random ports)
│   └── src/test/resources/features/*.feature
├── docker/
│   └── Dockerfile                  # one multi-stage Dockerfile, ARG MODULE
├── docker-compose.yml              # full system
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
| RabbitMQ management | http://localhost:15672 (weather / weather) |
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

## Testing

```bash
mvn test                               # unit tests (all modules, no Docker needed)
mvn verify                             # + integration tests (*IT, Testcontainers: Postgres, RabbitMQ, WireMock)
mvn -B verify -Pacceptance -pl acceptance-tests -am    # Cucumber E2E: whole stack via docker compose + WireMock
# Contract test against the REAL Open-Meteo API (needs the Internet, off by default):
mvn -B -pl weather-poller -am verify -Dexternal=true -Dit.test=OpenMeteoContractIT -Dfailsafe.failIfNoSpecifiedTests=false
```

The Cucumber report is written to `acceptance-tests/target/cucumber-report.html`.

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
