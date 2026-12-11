# Step 3 — alert-evaluator (code walkthrough)

**Goal of this step:** the service that decides *whether* a user must be notified. It consumes
rule events (from subscription-api, Step 2) and weather readings (from weather-poller, Step 4),
evaluates the rules, and publishes alerts (for the notifier, Step 5).

Until the poller exists, readings can be published by hand (RabbitMQ UI) or by the integration test.

## 1. What was built

```
alert-evaluator/
  AlertEvaluatorApplication       @SpringBootApplication
  config/ClockConfig              injectable Clock (fixed in tests)
  persistence/
    RuleReplica                   local copy of a rule + sourceVersion + currentlyTriggered + tombstone flag
    TriggeredAlert                one fired alert (immutable history row)
    RuleReplicaRepository         findByCityKeyAndActiveTrue
    TriggeredAlertRepository      findByUserIdOrderByTriggeredAtDesc
  strategy/
    ConditionEvaluator            Strategy interface
    TemperatureAbove/Below, WindSpeedAbove, PrecipitationAbove, HumidityAbove   one class per condition
    ConditionEvaluatorRegistry    EnumMap condition → strategy, refuses to start if incomplete
  service/
    RuleReplicaService            applies rule events if their version is newer
    RuleEvaluationService         edge-trigger logic, one transaction per reading
    AlertIdGenerator              deterministic alert id
    EvaluationResult              (rulesChecked, alertsFired, rearmed)
  messaging/
    RabbitTopologyConfig          exchanges, queues, bindings, DLQs, JSON converter, recoverer
    RuleEventConsumer             @RabbitListener alert-evaluator.rules   (Template Method subclass)
    ReadingConsumer               @RabbitListener alert-evaluator.readings (Template Method subclass)
    AlertPublisher                publishes to weather.alerts and WAITS for the broker confirm
    AlertPublishException
  web/AlertQueryController        GET /api/alerts?userId=...
  web/AlertResponse               JSON shape of an alert
  resources/application.yml       port 8083, retry/DLQ settings, publisher confirms
  resources/db/migration/V1__init.sql   rule_replica, triggered_alert
docker-compose.yml                + evaluator-db, alert-evaluator; subscription-api now waits for it
```

## 2. Follow the messages through the code

### 2a. A rule event arrives

`RuleChangedEvent(CREATED, rule 41b7, version 0, berlin, TEMPERATURE_ABOVE, 30)` on `subscription.rules / rule.created`.

| # | Where | What happens |
|---|---|---|
| 1 | RabbitMQ | Binding `rule.*` routes it to queue `alert-evaluator.rules`. |
| 2 | Spring AMQP + `Jackson2JsonMessageConverter` | JSON → `RuleChangedEvent` (type taken from the listener parameter, never from the sender's `__TypeId__` header). Header `x-correlation-id` → parameter `correlationId`. |
| 3 | `RuleEventConsumer.onMessage` → `consume(...)` | Template Method from `common`: correlation id into the MDC, then the hook `alreadyProcessed`. |
| 4 | `alreadyProcessed` → `RuleReplicaService.isStale` | Replica exists with version ≥ 0? First event, so no → continue. |
| 5 | `process` → `RuleReplicaService.apply` (transaction) | No row → `RuleReplica.fromEvent` → `save` → INSERT at commit. |
| 6 | Listener returns | Spring acks the message. RabbitMQ deletes it from the queue. |

Later `UPDATED v1 (threshold 35)`: same path, but the row exists, `1 > 0`, so `applyEvent` copies the
fields. The threshold changed, so `currentlyTriggered` is reset. Hibernate writes the UPDATE at commit
(dirty checking, no `save` call needed).

`DELETED v2`: `applyEvent` turns the row into a **tombstone** (`deleted = true, active = false, version 2`).

### 2b. A reading arrives

`WeatherReadingMessage(messageId 6f1c, berlin, 32.4 °C, ...)` on `weather.readings / reading.berlin`.

| # | Where | What happens |
|---|---|---|
| 1 | RabbitMQ | Binding `reading.#` → queue `alert-evaluator.readings`. |
| 2 | `ReadingConsumer.onMessage` → `consume(...)` | MDC, no duplicate hook (duplicates are harmless here, see §3). |
| 3 | `RuleEvaluationService.evaluate` (transaction starts) | `findByCityKeyAndActiveTrue("berlin")` → `[rule 41b7, threshold 30, not triggered]`. |
| 4 | `ConditionEvaluatorRegistry.forCondition(TEMPERATURE_ABOVE)` | → `TemperatureAboveEvaluator`. `actualValue` = 32.4, `isMet(32.4, 30)` = true. |
| 5 | met and not triggered → `fire` | `alertId = UUID.nameUUIDFromBytes("41b7…:6f1c…")`. `TriggeredAlert` saved. |
| 6 | `AlertPublisher.publish` | `convertAndSend("weather.alerts", "alert.console.temperature_above", alert, +x-correlation-id, CorrelationData)`, then **waits** (max 5 s) for the broker's ack. |
| 7 | back in `evaluate` | `markTriggered()`. Result `(1 checked, 1 fired, 0 rearmed)`. |
| 8 | transaction COMMIT | Alert row + `currently_triggered = true` are durable. |
| 9 | Listener returns → ack | `ReadingConsumer` logs the result line; the template logs the duration. |

Next reading at 33 °C: met, but already triggered → nothing. At 25 °C: not met, triggered → `rearm()`.
At 31 °C again: fires again with a new alert id (new reading id).

## 3. Failure cases, and what the code does about them

| Failure | Result | Where handled |
|---|---|---|
| Same rule event delivered twice | Second one: `version ≤ sourceVersion` → skipped. | `RuleEventConsumer.alreadyProcessed`, again in `RuleReplicaService.apply` |
| UPDATED v1 arrives after DELETED v2 | v1 is stale against the tombstone → ignored; the rule stays deleted. | `RuleReplica` tombstone |
| DELETED arrives before CREATED (CREATED lost or late) | Tombstone created from DELETED; the late CREATED v0 is stale. | `RuleReplicaService.apply` |
| Same reading delivered twice | Rule is already `currentlyTriggered` → no second alert. | edge trigger |
| Broker does not confirm the alert (nack / 5 s timeout / connection lost) | `AlertPublishException` → transaction rolls back (flag + alert row) → Spring AMQP retries the reading. | `AlertPublisher` |
| Alert published, then DB commit fails | Retry publishes the alert again with the **same** `alertId` → the notifier will drop it (Step 5). | `AlertIdGenerator` |
| Message cannot be read (bad JSON) or keeps failing | 3 attempts (wait 1 s, 2 s), then rejected without requeue → `weather.dlx` → `<queue>.dlq`. | `application.yml` retry + `RejectAndDontRequeueRecoverer` + queue args |
| Notifier's queue does not exist | Broker accepts the alert (confirm = ack) but returns it as unroutable → logged as ERROR. | `RabbitTopologyConfig.returnsLogger`; prevented by consumer-first start order |

## 4. Decisions taken in this step (beyond the Step 1 design)

| Decision | Why |
|---|---|
| **Publish alerts inside the transaction and wait for the confirm** (subscription-api publishes after commit) | The two services need different failure modes. For rule events the user's change must not fail because of the broker. For alerts a lost alert is the worst outcome; a duplicate is harmless thanks to the deterministic id. |
| **Tombstone instead of deleting the replica row** (design said "delete") | Found while implementing: with the row gone, a delayed older event would re-create a deleted rule. Columns `deleted` and `updated_at` added; architecture §4.3 and UC-04 updated. |
| **Reactivating a rule resets its trigger** (design reset only on city/condition/threshold change) | A user who switches a rule back on during a heat wave expects to be told about it. |
| `TriggeredAlert` stores `resolved_name` | The alert history shows "Berlin" without needing the reading. `toMessage` therefore needs only the rule (for channel/target). |
| `AlertResponse` record instead of returning the entity | Same reason as `RuleResponse` in Step 2: API shape independent of the table. |
| `setAlwaysConvertToInferredType(true)` on the converter | The consumer decides the target type, not a class name sent by another service. |
| `prefetch: 10`, `concurrency = "1"` on the rules listener | Rule events processed in order; small prefetch so another instance can take over work. |
| No `CorrelationIdFilter` here | The only HTTP endpoint is a read query that starts no cross-service work. Correlation ids matter on the messaging path, and that is covered by `AbstractMessageConsumer`. |
| Retry wording fixed in architecture §6.5 | 3 attempts means 2 waits (1 s, 2 s), not three (1/2/4 s). |
| alert-evaluator temporarily published on 8083 | Until the gateway step. |

## 5. Tests in this step

| Test | Kind | Proves |
|---|---|---|
| `ConditionEvaluatorsTest` | unit, parameterised | Each strategy reads its own field; "above"/"below" are strict at the boundary |
| `ConditionEvaluatorRegistryTest` | unit | Lookup for every condition; missing or duplicate strategy → start-up failure |
| `AlertIdGeneratorTest` | unit | Same input → same id; pinned expected value; different input → different id |
| `RuleReplicaTest` | unit | Copying, stale check, trigger reset rules, tombstone |
| `TriggeredAlertTest` | unit | Alert message fields and routing key |
| `RuleReplicaServiceTest` | unit (Mockito) | Insert, update without save, stale ignored, DELETE-first tombstone, `isStale` |
| `RuleEvaluationServiceTest` | unit (Mockito + real strategies) | Fire once, no repeat, rearm and fire again, boundary, per-rule strategy, publish failure propagates |
| `AlertPublisherTest` | unit (Mockito) | Exchange/key/correlation header; ack OK; nack, timeout, connection error → exception |
| `ConsumersTest` | unit (Mockito) | Consumers apply/skip/evaluate correctly |
| `AlertQueryControllerTest` | `@WebMvcTest` | JSON shape, missing `userId` → 400 problem+json |
| `AlertEvaluatorIT` | Testcontainers Postgres + RabbitMQ | Rule event → hot reading → exactly one alert with deterministic id and correlation header; repeated reading → none; alert visible via HTTP. Late stale event cannot resurrect a deleted rule. Bad JSON → retried → DLQ. |

Result on the development machine: **46 new unit tests passed (95 in total). The 3 new integration
tests were skipped (8 in total) because no Docker is installed there.**

## 6. Not verified yet

- `AlertEvaluatorIT` and `docker compose up` have not run (no Docker on this machine). In particular,
  the retry → DLQ path, the publisher-confirm wait against a real broker, and the declaration of the
  queues with their dead-letter arguments are only checked by that test.
- Queue arguments cannot be changed on an existing queue. If the dead-letter settings are ever
  changed, the queues must be deleted first (`docker compose down -v` is enough locally).
