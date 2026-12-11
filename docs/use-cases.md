# Weather Alert System — Use Cases

Actors are defined in `context-requirements.md` §4. Each use case lists the functional
requirements (FR) it covers and the Cucumber feature that tests it.

## 1. Use-case diagram

Mermaid has no native use-case diagram, so a flowchart is used: rounded nodes are actors,
stadium-shaped nodes are use cases, the box is the system boundary.

```mermaid
flowchart LR
    user(["👤 User"])
    sched(["⏱ Scheduler"])
    om(["🌐 Open-Meteo"])
    rcpt(["📨 Notification recipient"])
    ops(["🛠 Operator"])

    subgraph SYS["Weather Alert System"]
        uc1(["UC-01 Create alert rule"])
        uc2(["UC-02 View alert rules"])
        uc3(["UC-03 Update / deactivate rule"])
        uc4(["UC-04 Delete rule"])
        uc5(["UC-05 Poll weather"])
        uc6(["UC-06 Evaluate reading & trigger alert"])
        uc7(["UC-07 Deliver notification"])
        uc8(["UC-08 View history<br/>(readings, alerts, notifications)"])
        uc9(["UC-09 Inspect failed messages (DLQ)"])
    end

    user --- uc1 & uc2 & uc3 & uc4 & uc8
    sched --- uc5
    uc5 --- om
    uc5 -. "«triggers» via RabbitMQ" .-> uc6
    uc6 -. "«triggers» via RabbitMQ" .-> uc7
    uc7 --- rcpt
    ops --- uc9
```

## 2. Use cases

### UC-01 Create alert rule
| | |
|---|---|
| **Actor** | User |
| **Goal** | Register a condition to be watched. |
| **Covers** | FR-01, FR-05, FR-06, FR-14 |
| **Preconditions** | System running. |
| **Trigger** | `POST /api/rules` on the gateway. |

**Main flow**
1. User sends `{userId, city, condition, threshold, channel, channelTarget}`.
2. Gateway adds `X-Correlation-Id` (if missing) and forwards to subscription-api.
3. subscription-api validates the input and normalises the city key.
4. subscription-api saves the rule (`active = true`, `version = 0`).
5. After the DB transaction commits, subscription-api publishes `RuleChangedEvent(CREATED)`
   to exchange `subscription.rules` with routing key `rule.created`.
6. User receives **201 Created**, `Location: /api/rules/{id}` and the rule as JSON.
7. *(Async)* alert-evaluator stores a rule replica.

**Alternative flows**
- 3a. Invalid input (blank city, unknown condition, missing/invalid `channelTarget`) →
  **400** `ProblemDetail` listing the field errors; nothing saved, nothing published.
- 5a. RabbitMQ unreachable → the rule is saved, the event is lost and an error is logged.
  Known limitation, see `architecture.md` §13 (transactional outbox).

**Postconditions** Rule stored in `subscription_db`. Replica stored in `evaluator_db` shortly after.
On the next poll the city is included.

---

### UC-02 View alert rules
| | |
|---|---|
| **Actor** | User |
| **Covers** | FR-02 |
| **Trigger** | `GET /api/rules?userId=alice` or `GET /api/rules/{id}` |

**Main flow** Gateway → subscription-api → repository → **200** with JSON list / object.
**Alternative** Unknown id → **404** `ProblemDetail`.

---

### UC-03 Update / deactivate rule
| | |
|---|---|
| **Actor** | User |
| **Covers** | FR-03, FR-05, FR-06 |
| **Trigger** | `PUT /api/rules/{id}` |

**Main flow**
1. Same validation as UC-01.
2. Rule updated; JPA `@Version` increments.
3. After commit, `RuleChangedEvent(UPDATED)` with the new `version` is published (`rule.updated`).
4. **200** with the updated rule.
5. *(Async)* evaluator applies the event **only if** `event.version > replica.version`
   (protects against out-of-order delivery). If the condition, threshold or city changed, the
   replica's `currentlyTriggered` flag is reset so the rule is re-armed.

**Alternative** Unknown id → 404. Setting `active=false` keeps the rule but the evaluator skips
it and the city disappears from the poll list if no other rule uses it.

---

### UC-04 Delete rule
| | |
|---|---|
| **Actor** | User |
| **Covers** | FR-04, FR-06 |
| **Trigger** | `DELETE /api/rules/{id}` |

**Main flow** Rule deleted → after commit `RuleChangedEvent(DELETED)` (`rule.deleted`) →
**204 No Content** → evaluator turns the replica into an inactive *tombstone* (so a late, older
event cannot bring the rule back). History (alerts, notifications) is kept.
**Alternative** Unknown id → 404.

---

### UC-05 Poll weather
| | |
|---|---|
| **Actor** | Scheduler (primary), Open-Meteo (supporting) |
| **Covers** | FR-07, FR-08, NFR-02, NFR-09 |
| **Trigger** | `@Scheduled(fixedDelay = poller.interval)`, default `PT10M`. |

**Main flow**
1. `WeatherPollingJob` starts a poll cycle with a new correlation id.
2. `SubscriptionApiClient` calls `GET http://subscription-api:8081/internal/cities` →
   e.g. `["berlin","yerevan"]`. The list is saved to `tracked_city` (last-known copy).
3. For each city key:
   1. If the city has no coordinates yet → `OpenMeteoGeocodingAdapter` resolves them once and
      caches them in `tracked_city`.
   2. `ResilientWeatherProvider` (retry + circuit breaker) → `OpenMeteoWeatherAdapter` →
      `GET https://api.open-meteo.com/v1/forecast?latitude=..&longitude=..&current=...`.
   3. The reading is saved in `weather_reading` and published to `weather.readings` with
      routing key `reading.<cityKey>`.

**Alternative flows**
- 2a. subscription-api down / circuit open → use the cities already in `tracked_city`; log a warning.
- 3.1a. Geocoding returns no result → mark the city as unresolvable, skip it, log a warning.
- 3.2a. Open-Meteo fails after 3 retries, or the circuit is open → skip **this city** for this
  cycle; other cities continue. Nothing is published for that city.
- 1a. No active cities → cycle ends immediately.

---

### UC-06 Evaluate reading & trigger alert
| | |
|---|---|
| **Actor** | (system) — triggered by a message on `alert-evaluator.readings` |
| **Covers** | FR-09, FR-10, FR-11, NFR-03 |

**Main flow**
1. `ReadingConsumer` receives `WeatherReadingMessage`.
2. `RuleEvaluationService` loads all **active** replicas for `cityKey`.
3. For each replica, `ConditionEvaluatorRegistry` returns the Strategy for its condition; the
   strategy extracts the metric (e.g. temperature) and compares it with the threshold.
4. **Met and not currently triggered** → create `TriggeredAlert` with a *deterministic*
   `alertId = UUIDv3(ruleId + readingMessageId)`, set `currentlyTriggered = true`, publish
   `AlertTriggeredMessage` to `weather.alerts` with key `alert.<channel>.<condition>`.
5. **Not met and currently triggered** → set `currentlyTriggered = false` (re-arm). No message.
6. Otherwise → nothing.
7. Transaction commits; message is acknowledged.

**Alternative flows**
- 3a. No replicas for the city → nothing to do, ack.
- 7a. Exception → Spring AMQP retries 3× with back-off; then the message goes to
  `alert-evaluator.readings.dlq`. Because `alertId` is deterministic, a retry that re-publishes
  the same alert produces the same id, and the notifier drops the duplicate (UC-07 step 2).

---

### UC-07 Deliver notification
| | |
|---|---|
| **Actor** | Notification recipient (supporting) |
| **Covers** | FR-12, FR-13, NFR-03 |
| **Trigger** | Message on `notifier.alerts`. |

**Main flow**
1. `AlertConsumer` receives `AlertTriggeredMessage`.
2. Idempotency hook: if a `notification` with this `alertId` and status `SENT` exists → ack and stop.
3. `NotificationChannelFactory.create(channel, channelTarget)` builds the concrete channel.
4. `NotificationMessageFormatter` builds subject + body, e.g.
   *"Berlin: temperature 32.4 °C is above your threshold 30.0 °C"*.
5. Channel sends: CONSOLE → log line; WEBHOOK → `POST` JSON to the URL; EMAIL → SMTP to Mailpit.
6. Notification saved with status `SENT`, `sentAt`.

**Alternative flows**
- 5a. Delivery fails (webhook 5xx / timeout, SMTP down) → notification saved/updated as
  `FAILED` with the error and attempt count; exception rethrown → 3 retries with back-off →
  `notifier.alerts.dlq`.

---

### UC-08 View history
| | |
|---|---|
| **Actor** | User |
| **Covers** | FR-15 |

| Request (via gateway) | Served by | Data |
|---|---|---|
| `GET /api/readings/latest?city=berlin` | weather-poller | Latest stored reading for a city |
| `GET /api/alerts?userId=alice` | alert-evaluator | Triggered alerts |
| `GET /api/notifications?userId=alice` | notifier | Notifications and their status |

Each service answers **only from its own database** — there is no cross-service join.

---

### UC-09 Inspect failed messages
| | |
|---|---|
| **Actor** | Operator |
| **Covers** | NFR-03, NFR-06 |

**Main flow** Operator opens the RabbitMQ management UI (`http://localhost:15672`), looks at
`*.dlq` queues, reads the message headers (`x-death`, `x-exception-message`,
`x-correlation-id`) and finds the matching log lines by correlation id. Replaying a message
(using the UI's "move messages") is a manual action.

## 3. Acceptance scenarios (Gherkin)

This sketch was the specification. The real feature files (Step 7) are in
`acceptance-tests/src/test/resources/features/`:
`01-rule-management.feature`, `02-end-to-end-alerting.feature`, `03-resilience.feature`.

Differences from the sketch:

- The "reject" and "no alert" scenarios have one extra check each (the rule was NOT stored; NO
  notification was recorded).
- The resilience scenario is reordered: the rule is created *during* the outage, so the poller actually has
  a city to (fail to) poll. "The poller runs" becomes "the poller tries to fetch the weather 2 times",
  because a failing call is retried and a cycle can make several requests.

The sketch as originally written:

```gherkin
Feature: Alert rule management (UC-01..UC-04)
  Scenario: Create and read back a rule
    When I create a rule for user "alice" in "Berlin" with TEMPERATURE_ABOVE 30 via CONSOLE
    Then the response status is 201
    And user "alice" has 1 rule for city "berlin"

  Scenario: Reject a webhook rule without a valid URL
    When I create a rule for user "alice" in "Berlin" with TEMPERATURE_ABOVE 30 via WEBHOOK to "not-a-url"
    Then the response status is 400

Feature: End-to-end alerting (UC-05..UC-07)
  Scenario: Heat alert is delivered to a webhook
    Given Open-Meteo reports 32.4 °C for "Berlin"
    And user "alice" has a rule for "Berlin" with TEMPERATURE_ABOVE 30 via WEBHOOK
    When the poller runs
    Then within 30 seconds the webhook receives an alert for "Berlin" with value 32.4
    And user "alice" has 1 notification with status SENT

  Scenario: No alert when the threshold is not crossed
    Given Open-Meteo reports 25.0 °C for "Berlin"
    And user "alice" has a rule for "Berlin" with TEMPERATURE_ABOVE 30 via WEBHOOK
    When the poller runs twice
    Then the webhook receives no alert

  Scenario: Alert fires only once while the condition stays true (edge trigger)
    Given Open-Meteo reports 32.4 °C for "Berlin"
    And user "alice" has a rule for "Berlin" with TEMPERATURE_ABOVE 30 via WEBHOOK
    When the poller runs 3 times
    Then the webhook receives exactly 1 alert

Feature: Resilience (UC-05 alt flows)
  Scenario: Open-Meteo outage does not break rule management
    Given Open-Meteo returns HTTP 503
    When the poller runs
    Then creating a rule still returns 201
    And no alert is delivered
```
