# Step 2 — Foundation + subscription-api (code walkthrough)

**Goal of this step:** a buildable multi-module project, the shared `common` module, and the first
complete service (`subscription-api`) with unit and integration tests, runnable with Docker Compose.
The other services follow in later steps, so each review stays small enough to read line by line.

Each source file also carries comments that explain *why* it is written the way it is. This page is the map.

## 1. What was built

```
pom.xml                         root/aggregator: Spring Boot 3.5.16 parent, modules, failsafe, finalName
common/                         plain jar (no Spring Boot)
  message/                      Condition, ChannelType, RuleChangeType, RuleChangedEvent,
                                WeatherReadingMessage, AlertTriggeredMessage
  messaging/                    MessagingNames, MessageHeaders, AbstractMessageConsumer (Template Method)
subscription-api/
  SubscriptionApiApplication    @SpringBootApplication
  config/ClockConfig            injectable Clock
  domain/AlertRule              JPA entity, no setters, @Version
  persistence/AlertRuleRepository   Spring Data repository (Repository pattern)
  service/AlertRuleService      use cases, publishes in-process RuleChangedEvent
  messaging/RabbitConfig        exchange, JSON converter, broker feedback
  messaging/RuleEventPublisher  AFTER_COMMIT → RabbitMQ (Publish/Subscribe)
  web/…                         controllers, request/response records, validation, error handling, correlation id
  resources/application.yml     configuration
  resources/db/migration/V1__init.sql   Flyway schema
docker/Dockerfile               one multi-stage Dockerfile for every service (ARG MODULE)
docker-compose.yml              rabbitmq + subscription-db + subscription-api
```

## 2. Follow one request through the code

`POST /api/rules` with `{"userId":"alice","city":" Berlin ","condition":"TEMPERATURE_ABOVE","threshold":30,"channel":"CONSOLE"}`

| # | Where | What happens |
|---|---|---|
| 1 | `CorrelationIdFilter` | Takes `X-Correlation-Id` or generates one. Puts it into the MDC (every log line now shows `cid=...`) and echoes it in the response. |
| 2 | Spring MVC + Jackson | JSON → `CreateRuleRequest`. An unknown enum such as `"SNOWING"` fails here → 400. |
| 3 | `@Valid` → Hibernate Validator | `@NotBlank`/`@NotNull`/`@Size` on fields, then `@ValidChannelTarget` on the class (`ChannelTargetValidator`). On failure → `MethodArgumentNotValidException` → `GlobalExceptionHandler` → 400 problem+json with an `errors` map and `correlationId`. |
| 4 | `AlertRuleController.create` | Calls the service. |
| 5 | `AlertRuleService.create` (transaction starts) | `new AlertRule(UUID.randomUUID(), ...)`: city trimmed, `cityKey = "berlin"`, CONSOLE target forced to null, timestamps from the `Clock`. |
| 6 | `repository.saveAndFlush` | INSERT is sent now, and Hibernate sets `version = 0`. |
| 7 | `events.publishEvent(RuleChangedEvent CREATED v0)` | In-process only. Spring parks it until the transaction ends. |
| 8 | transaction COMMIT | Row is durable in `subscription_db`. |
| 9 | `RuleEventPublisher.publish` (AFTER_COMMIT) | `convertAndSend("subscription.rules", "rule.created", event)` with header `x-correlation-id`. JSON via Boot's ObjectMapper (ISO dates). If RabbitMQ is down: logged as an error, the request still succeeds (known dual-write limitation). |
| 10 | Controller | `201 Created`, `Location: /api/rules/{id}` (relative, gateway-safe), body `RuleResponse`. |

## 3. Decisions taken in this step (beyond the Step 1 design)

| Decision | Why |
|---|---|
| Spring Boot **3.5.16** + (later) Spring Cloud **2025.0.3** | Latest 3.x line, as required. Boot 4 exists but the brief says Boot 3. |
| `common` is a plain jar with only `slf4j-api` | A shared module with heavy dependencies couples all services. The services bring Jackson and Spring themselves. |
| `Long version` (object, not primitive) | Spring Data then sees "new entity" when version is null → plain INSERT, no extra SELECT. |
| Column `condition_type` instead of `condition` | `condition` is a reserved word in several SQL dialects. |
| No separate `RuleChanged` event class | The contract record `RuleChangedEvent` is built in the service (after `saveAndFlush`, when the version is known) and used as the in-process event too. One class fewer, same behaviour. |
| DELETED event version = last version + 1 | Otherwise the evaluator's "apply only if newer" rule would ignore deletes (found while implementing; architecture §6.6 updated). |
| Relative `Location` header | An absolute one would contain the internal host `subscription-api:8081`. |
| Integration tests use `@Testcontainers(disabledWithoutDocker = true)` | On a machine without Docker they are *skipped*, not failed, so `mvn verify` stays green. |
| RabbitMQ user `weather` in Compose | RabbitMQ's `guest` user can only log in from localhost, i.e. not from another container. |
| subscription-api temporarily published on 8081 | Until the gateway step. Then only 8080 is published. |

## 4. Tests in this step

| Test | Kind | Proves |
|---|---|---|
| `AbstractMessageConsumerTest` | unit | Template order, duplicate skip, MDC set and always cleared, exceptions propagate |
| `MessagingNamesTest` | unit | Routing-key slugs ("St. Louis" → `reading.st-louis`), DLQ names |
| `MessageContractTest` | unit | JSON field names, ISO timestamps, unknown fields ignored, routing keys |
| `AlertRuleTest` | unit | City-key normalisation, CONSOLE target nulled, update semantics |
| `ChannelTargetValidatorTest` | unit (real validator engine) | 13 channel/target combinations, error attached to `channelTarget` |
| `AlertRuleServiceTest` | unit (Mockito) | Events: CREATED v0, UPDATED new version, DELETED last+1, nothing on 404 |
| `RuleEventPublisherTest` | unit (Mockito) | Exchange, routing key, correlation header; broker failure not thrown |
| `AlertRuleControllerTest` | `@WebMvcTest` slice | 201 + Location, 400 problem with field errors, 404, 204, correlation header |
| `AlertRuleRepositoryIT` | Testcontainers Postgres | Flyway + Hibernate validate, distinct active city keys, ordering, version 0 |
| `SubscriptionApiIT` | Testcontainers Postgres + RabbitMQ | Full lifecycle publishes rule.created/updated/deleted with versions 0/1/2 and the correlation header. A rejected request publishes nothing. |

Result on the development machine: **49 unit tests passed. The 5 integration tests were skipped because
no Docker is installed there.** Run `mvn verify` on a machine with Docker to execute them.

## 5. Not verified yet

- The integration tests and `docker compose up` have not run (no Docker on the machine used for
  this step). They compile, and their configuration follows the Testcontainers / Compose documentation.
  The first run with Docker is the real check.
