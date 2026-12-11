# Prompt Log

All prompts given to the AI assistant (Claude Code) during this project, in order, verbatim.
Each entry records what was produced so the work can be traced.

---

## #1 — 2026-12-10 — Step 1: design only

**Prompt (verbatim):**

```text
University final project, Part 2 — a DISTRIBUTED "Weather Alert System". Unrelated to Part 1.
Explain your decisions; I must understand every line.

Stack: Java 21, Spring Boot 3, Maven multi-module, Spring AMQP + RabbitMQ, Spring Data JPA
(separate database per service), RestClient, Docker Compose, JUnit 5, Mockito, Cucumber,
Testcontainers.

SERVICES (one Maven module each, plus a `common` module for shared message DTOs):
- gateway – single entry point (Spring Cloud Gateway or a simple routing service)
- subscription-api – MY REST API: CRUD for users' alert rules (city, condition, threshold)
- weather-poller – calls the public Open-Meteo API (no key) on a @Scheduled timer,
  publishes readings to RabbitMQ
- alert-evaluator – consumes readings, evaluates rules, publishes triggered alerts
- notifier – consumes alerts, delivers via console/webhook/email

HARD REQUIREMENTS:
- ≥1 public API call (Open-Meteo), ≥1 own REST API, RabbitMQ message broker.
- At least 7 design patterns as explicit classes in MY code (candidates: API Gateway,
  Publish/Subscribe, Adapter for Open-Meteo, Repository, Strategy for alert rules,
  Factory for notification channels, Retry/Circuit Breaker, Template Method for consumers,
  Database-per-service).
- Each service owns its own data; no shared database.
- Unit tests AND acceptance tests (Cucumber end-to-end scenarios).

STEP 1 — DESIGN ONLY, NO CODE YET. Create:
1. docs/context-requirements.md
2. docs/use-cases.md
3. docs/architecture.md – service boundaries, data ownership per service, why distributed
   (vs monolith), sync (REST) vs async (RabbitMQ) communication, exchange/queue/routing-key names
4. docs/uml/*.md – Mermaid: component/deployment diagram, sequence diagram of the full
   "reading → alert → notification" message flow, class diagrams per service
5. docs/design-patterns.md – pattern | service/class | why it fits
6. docs/prompts.md – log this prompt as entry #1
7. README.md – overview, planned module structure, how docker-compose will run it

Stop after Step 1 and wait for my review.
```

**Result:**
- Created `docs/context-requirements.md`, `docs/use-cases.md`, `docs/architecture.md`,
  `docs/design-patterns.md`, `docs/prompts.md`, `README.md`.
- Created `docs/uml/component-deployment.md`, `docs/uml/sequence-reading-to-notification.md`,
  and class diagrams `docs/uml/class-{common,gateway,subscription-api,weather-poller,alert-evaluator,notifier}.md`.
- All Mermaid blocks were checked with the Mermaid 11 parser.
- No code was written. Waiting for review.

**Key decisions to review** (see `architecture.md` §12):
Spring Cloud Gateway Server MVC. Topic exchanges with consumer-owned queues. Rule replica in
alert-evaluator via events, but REST `/internal/cities` for the poller. Edge-triggered alerts.
Deterministic `alertId` + idempotent notifier. One Postgres container per service. Added
libraries: Resilience4j, Flyway, WireMock, Awaitility, Mailpit, Actuator.
