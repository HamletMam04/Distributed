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

---

## #2 — 2026-12-10 — Push

**Prompt (verbatim):**

```text
first push
```

**Result:** committed the Step 1 documents to `main` (`db42ccd`) and pushed to `origin`
(https://github.com/HamletMam04/Distributed). First push of the repository.

---

## #3 — 2026-12-10 — Step 2: foundation + subscription-api

**Prompt (verbatim):**

```text
start step 2
```

**Interpretation:** the brief defines only Step 1, so the assistant defined Step 2 as
"build foundation + the first complete service". Each later step adds one service, so every
review stays readable line by line.

**Result:**
- Root `pom.xml` (Spring Boot 3.5.16), `.gitignore`, `.dockerignore`.
- `common` module: message records/enums, `MessagingNames`, `MessageHeaders`,
  `AbstractMessageConsumer` (Template Method) + 15 unit tests.
- `subscription-api`: entity, repository, service, controllers, validation, RFC 7807 errors,
  correlation id, after-commit RabbitMQ publishing, Flyway V1 + 34 unit tests + 5 Testcontainers ITs.
- `docker/Dockerfile` (multi-stage, `ARG MODULE`), `docker-compose.yml` (RabbitMQ,
  subscription-db, subscription-api).
- Walkthrough: `docs/steps/step-2-foundation.md`. Docs updated: column `condition_type`,
  DELETED version = last + 1, subscription-api class diagram matches the code.
- `mvn verify`: 49 unit tests pass. The 5 integration tests were skipped (no Docker on the
  machine). `docker compose up` has not been run yet, for the same reason.

---

## #4 — 2026-12-10 — Commit and push Step 2

**Prompt (verbatim):**

```text
commit and push
```

**Result:** committed Step 2 to `main` (`9eb1d71`) and pushed to `origin`.

---

## #5 — 2026-12-11 — Step 3: alert-evaluator

**Prompt (verbatim):**

```text
start step 3
```

**Interpretation:** the next service in the plan is alert-evaluator, the consumer of the rule
events built in Step 2.

**Result:**
- `alert-evaluator` module: rule replica (event-carried state transfer, version check, tombstones),
  5 condition strategies + fail-fast registry, edge-triggered evaluation, deterministic alert ids,
  alert publishing with awaited publisher confirms, consumer-side topology with DLQs and retry,
  `GET /api/alerts`, Flyway V1.
- 46 unit tests + 3 Testcontainers ITs.
- `docker-compose.yml`: `evaluator-db`, `alert-evaluator`; subscription-api now starts after it
  (consumer-first).
- Walkthrough: `docs/steps/step-3-alert-evaluator.md`. Docs updated: tombstones instead of deleting
  replicas (architecture §4.3, UC-04), publish-before-commit (§6.6), retry wording (§6.5), sequence
  diagram, evaluator class diagram matches the code.
- `mvn verify`: 95 unit tests pass; the 8 integration tests were skipped (no Docker on the machine).

---

## #6 — 2026-12-11 — Commit and push Step 3

**Prompt (verbatim):**

```text
commit and push
```

**Result:** committed Step 3 to `main` (`46630ed`) and pushed to `origin`.

---

## #7 — 2026-12-11 — Step 4: weather-poller

**Prompt (verbatim):**

```text
start step 4
```

**Interpretation:** the next service in the plan is weather-poller, the producer of the readings
that alert-evaluator (Step 3) consumes.

**Result:**
- `common`: `CityKeys` (shared city-key rule); subscription-api's `AlertRule` delegates to it.
- `weather-poller` module: ports and adapters, Open-Meteo adapters (Adapter), Resilience4j retry +
  circuit breaker in `ResilientWeatherProvider` (Decorator) and `SubscriptionApiClient` (with
  fallback to the last known city list), geocoding cache, scheduled job with a correlation id per
  cycle, reading publisher, `GET /api/readings/latest`, Flyway V1.
- New libraries: Resilience4j 2.4.0 (core modules), WireMock 3.13.2 (tests).
- 42 unit tests (several against WireMock, i.e. real HTTP) + 2 Testcontainers ITs. Test fixtures are
  recorded real Open-Meteo answers.
- `docker-compose.yml`: `poller-db`, `weather-poller` (`POLLER_INTERVAL` overridable).
- Walkthrough: `docs/steps/step-4-weather-poller.md`. Docs updated: poller and common class diagrams
  match the code, architecture §4.2 and §8, sequence-diagram note.
- `mvn verify`: 137 unit tests pass; the 10 integration tests were skipped (no Docker on the machine).

---

## #8 — 2026-12-11 — Commit and push Step 4

**Prompt (verbatim):**

```text
commit and push
```

**Result:** committed Step 4 to `main` (`b29d015`) and pushed to `origin`.

---

## #9 — 2026-12-11 — Question: what is the application about?

**Prompt (verbatim):**

```text
what is this application even about?
```

**Result:** explanation in the chat (no files changed): purpose for the user, the services and how they
talk, and why the brief's requirements lead to this split.

---

## #10 — 2026-12-11 — Step 5: notifier

**Prompt (verbatim):**

```text
start step 5
```

**Interpretation:** the next service in the plan is the notifier, the consumer of the alerts that
alert-evaluator publishes.

**Result:**
- `notifier` module: idempotent alert consumer (alertId UNIQUE, skip if SENT), channel factory
  (Factory) with console / webhook / e-mail channels, formatter, delivery bookkeeping (SENT/FAILED,
  attempts, last error), retry + DLQ, `GET /api/notifications`, Flyway V1.
- 25 unit tests (webhook tests against WireMock) + 3 Testcontainers ITs.
- `docker-compose.yml`: `notifier-db`, `mailpit`, `notifier`; alert-evaluator now waits for the notifier
  (consumer-first chain complete).
- Walkthrough: `docs/steps/step-5-notifier.md`. Docs updated: notifier class diagram matches the code,
  sequence diagram, architecture §6.6 and §13 (SSRF, at-least-once crash window).
- `mvn verify`: 162 unit tests pass; the 13 integration tests were skipped (no Docker on the machine).

---

## #11 — 2026-12-11 — Commit and push Step 5

**Prompt (verbatim):**

```text
commit and push
```

**Result:** committed Step 5 to `main` (`b0811f7`) and pushed to `origin`.

---

## #12 — 2026-12-11 — Question: what is left?

**Prompt (verbatim):**

```text
what else is left?
```

**Result:** answer in the chat (no files changed): Step 6 gateway, Step 7 Cucumber acceptance tests
(last unmet hard requirement), a first real run with Docker, and final polish.

---

## #13 — 2026-12-11 — Step 6: gateway

**Prompt (verbatim):**

```text
start step 6
```

**Result:**
- `gateway` module: Spring Cloud Gateway Server MVC (Spring Cloud 2025.0.3, BOM in this module only),
  routing table in Java, correlation-id before/after filters, 503 problem+json for unreachable services,
  `/internal/**` not routed, HTTP/1.1 client with timeouts.
- 8 tests against 4 WireMock servers (real HTTP, run without Docker). Two problems found and fixed by
  them: HTTP/2 upgrade breaking POST forwarding; read-only headers on the gateway's own error answer.
- `docker-compose.yml`: `gateway` on 8080; the temporary ports 8081–8084 removed.
- Walkthrough: `docs/steps/step-6-gateway.md`. Docs updated: gateway class diagram, architecture §7.1, README demo.
- `mvn verify`: 170 unit tests pass; the 13 integration tests were skipped (no Docker on the machine).

---

## #14 — 2026-12-11 — Commit Step 6

**Prompt (verbatim):**

```text
commint and push
```

**Result:** committed Step 6 to `main` (`24c349a`) and pushed to `origin`.

---

## #15 — 2026-12-11 — Step 7: Cucumber acceptance tests

**Prompt (verbatim):**

```text
start step 7
```

**Result:**
- `acceptance-tests` module: Cucumber 7.34.9 on the JUnit Platform (JUnit 5.14 in this module only),
  6 scenarios in 3 feature files (rule management, end-to-end alerting incl. edge trigger, Open-Meteo outage).
- The whole stack runs with Docker Compose through Testcontainers, plus `docker-compose.acceptance.yml`
  (WireMock as Open-Meteo and webhook receiver, 2 s polling, random host ports). Runs only with `-Pacceptance`.
- `OpenMeteoContractIT` in weather-poller: 2 tests against the real Open-Meteo API, enabled by `-Dexternal=true`.
- Walkthrough: `docs/steps/step-7-acceptance-tests.md`. Docs updated: README, architecture §11, test deployment
  in component-deployment, use-cases §3, new `docs/uml/class-acceptance-tests.md`.
- Verified: Cucumber dry run (all 26 steps bound, order 01 → 03); contract test passed against the real API;
  `mvn verify` 170 unit tests pass, 15 ITs skipped (13 need Docker, 2 opt-in).
  **The acceptance scenarios themselves have not run: no Docker on the machine.**

---

## #16 — 2026-12-11 — Commit Step 7

**Prompt (verbatim):**

```text
commit and push
```

**Result:** committed Step 7 to `main` (`608e1ad`) and pushed to `origin`.

---

## #17 — 2026-12-11 — Installing Docker

**Prompts (verbatim, in order):**

```text
docker command not found
```

```text
i did this but docker still doesnt show up 

brew install --cask docker     # or download it from docker.com → "Docker Desktop for Mac (Apple Silicon)"
open -a Docker                 # first start: accept the terms; macOS asks for your password once
```

```text
ok works now
```

**Result:** Docker Desktop installed (Homebrew cask `docker-desktop`). The first attempt failed because zsh does not
treat `#` as a comment, so the pasted comments became extra arguments to `brew`.

Then the first runs with Docker. They found and fixed five problems (details: `docs/steps/step-7-acceptance-tests.md` §5):
- 3 integration tests: auto-delete test queues vanished after the first receive (test bug).
- alert-evaluator could not start: `new Declarables(ExchangeBuilder...build())` picked the `Collection`
  constructor → ClassCastException (**production bug**).
- Acceptance set-up: Testcontainers cannot parse `!override`/`!reset` → host ports via `${..._PORTS:-default}`
  in `docker-compose.yml`; WireMock readiness and host ports read without `withExposedService`.

Final results: `mvn -B verify` 170 unit + 13 integration tests pass; `-Pacceptance` 6/6 Cucumber scenarios pass.

---

## #18 — 2026-12-11 — Questions during the run

**Prompts (verbatim):**

```text
did it pass?
```

```text
why isnt my docker opening?
```

```text
its not opening
```

```text
did the test pass?
```

**Result:** answers in the chat. Docker Desktop runs in the menu bar; its window was opened with
`open "docker-desktop://dashboard/containers"`. The acceptance tests passed (6/6).
