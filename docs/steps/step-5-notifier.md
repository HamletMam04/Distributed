# Step 5 — notifier (code walkthrough)

**Goal of this step:** the last service of the pipeline. It consumes the alerts published by
alert-evaluator (Step 3) and delivers each one **once** to the user: as a log line, an HTTP POST to
their webhook, or an e-mail. Every delivery is recorded and can be queried.

After this step the whole processing chain runs in Docker Compose:
rule → reading → alert → notification. Only the gateway (Step 6) and the acceptance tests (Step 7)
remain.

## 1. What was built

```
notifier/
  NotifierApplication              @SpringBootApplication, @ConfigurationPropertiesScan
  config/NotifierProperties        notifier.mail-from, notifier.webhook-timeout
  config/ClockConfig
  messaging/
    RabbitTopologyConfig           weather.alerts → notifier.alerts (+ DLX, DLQ), JSON converter, recoverer
    AlertConsumer                  @RabbitListener; Template Method + idempotent consumer
  service/
    NotificationService            one delivery attempt + bookkeeping (SENT / FAILED, attempts)
    NotificationMessageFormatter   alert → subject + body text
  channel/
    NotificationChannel            interface: type(), send(content)
    NotificationChannelFactory     FACTORY: creates the right channel for (type, target)
    Console/Webhook/EmailNotificationChannel
    NotificationContent            subject + body + the alert
    NotificationDeliveryException
  persistence/                     Notification (alert_id UNIQUE), NotificationStatus, NotificationRepository
  web/                             NotificationQueryController, NotificationResponse
  resources/application.yml        port 8084, SMTP (Mailpit), retry, mail health check off
  resources/db/migration/V1__init.sql
docker-compose.yml                 + notifier-db, mailpit, notifier; alert-evaluator now waits for the notifier
```

## 2. Follow one alert through the code

`AlertTriggeredMessage(alert c3e0, alice, Berlin, TEMPERATURE_ABOVE 30, actual 32.4, WEBHOOK, http://hooks.example/a)`
on `weather.alerts / alert.webhook.temperature_above`.

| # | Where | What happens |
|---|---|---|
| 1 | RabbitMQ | Binding `alert.#` → queue `notifier.alerts`. |
| 2 | `AlertConsumer.onMessage` → `consume(...)` | Template Method: correlation id (the poll cycle's id, carried all the way from the poller) into the MDC. |
| 3 | `alreadyProcessed` | `existsByAlertIdAndStatus(c3e0, SENT)` → no → continue. (Yes → log "duplicate", ack, done.) |
| 4 | `NotificationService.deliver` | `findByAlertId(c3e0)`: no earlier attempt → `Notification.forAlert(...)`. |
| 5 | `NotificationMessageFormatter.format` | Subject "Weather alert: Berlin, temperature above 30.0 °C", body "Berlin: temperature 32.4 °C is above your threshold of 30.0 °C (observed … UTC)." `startAttempt` → attempts = 1. |
| 6 | `NotificationChannelFactory.create(WEBHOOK, url)` | Checks the URL, returns `new WebhookNotificationChannel(sharedClient, uri)`. |
| 7 | `WebhookNotificationChannel.send` | `POST http://hooks.example/a` with `{"subject","body","alert":{…}}`, 3 s timeout. 2xx → OK. |
| 8 | back in `deliver` | `markSent(now)` → `save` → row `SENT, attempts 1`. |
| 9 | Listener returns | Ack. RabbitMQ removes the message. |

For EMAIL, step 6/7 become `EmailNotificationChannel` → `JavaMailSender.send` → Mailpit
(see http://localhost:8025). For CONSOLE, a log line `ALERT for alice: …`.

## 3. Failure cases, and what the code does about them

| Failure | Result | Where handled |
|---|---|---|
| Same alert arrives twice (redelivery, or the evaluator re-published it with the same id) | Second one is skipped: a SENT row exists. | `AlertConsumer.alreadyProcessed` |
| Webhook answers 5xx / 4xx / times out / refuses the connection | Row saved as `FAILED` with the error, exception rethrown → retry (wait 1 s, 2 s): the same row, `attempts` 2, 3. Still failing → DLQ `notifier.alerts.dlq`. | `NotificationService`, retry config, `RejectAndDontRequeueRecoverer` |
| Webhook recovers between attempts | Next attempt: same row → `SENT`, `lastError` cleared. | `NotificationService` |
| SMTP server down | Same as webhook failure. The notifier stays HEALTHY (mail health check off), so the rest of the system keeps starting and running. | `application.yml` |
| Target missing or not a URL (only possible with a hand-made message) | `IllegalArgumentException` → recorded as FAILED → retried → DLQ. | `NotificationChannelFactory` |
| Two notifier instances get the same alert at the same moment | Both may send; the second INSERT hits the UNIQUE constraint and is retried, then skipped as already SENT. | `alert_id UNIQUE` |
| Notifier crashes after sending, before saving SENT | Alert redelivered and sent again (at-least-once). Documented: architecture §13, item 9. | — |

## 4. Decisions taken in this step (beyond the Step 1 design)

| Decision | Why |
|---|---|
| **`NotificationService` is not `@Transactional`** | One transaction would roll back the FAILED row together with the exception, losing the attempt history. It would also hold a DB connection during slow sends. |
| **Actuator mail health check switched off** | Otherwise an SMTP outage marks the notifier DOWN, and Compose would not start alert-evaluator (which waits for a healthy notifier). An SMTP outage is what queue + retry + DLQ are for. |
| **One shared webhook `RestClient`**, built in the factory (design: one per alert) | Building a client is the expensive part; the channel object is cheap. |
| The factory must use **Spring Boot's** `RestClient.Builder` | Found by a failing test: a bare `RestClient.builder()` writes dates as numbers (`1784034000.0`); Boot's writes ISO strings. The webhook JSON must match the documented contract. The test now configures the same behaviour. |
| Webhook body = `{subject, body, alert}` (design: alert fields plus subject/body at the top level) | Nesting keeps the contract record unchanged and the receiver gets both human text and machine data. |
| `Notification.startAttempt` counts every try | `attempts` = 3 after a retry sequence that ended in the DLQ: visible via `GET /api/notifications`. |
| JavaMail timeouts 3 s | JavaMail's default is "wait forever"; a hanging SMTP server would block the listener thread. |
| Mailpit depends_on: `service_started`, not healthy | Same reasoning as the health check: SMTP is optional for the notifier to run. |
| Topology helper duplicated from alert-evaluator, not moved to `common` | `common` deliberately has no Spring AMQP dependency. |
| Two new documented limitations | SSRF via user-supplied webhook URLs; the at-least-once crash window (architecture §13, items 8 and 9). |
| notifier temporarily published on 8084, Mailpit UI on 8025 | Until the gateway step; Mailpit's UI stays published (it is for showing e-mails). |

## 5. Tests in this step

| Test | Kind | Proves |
|---|---|---|
| `NotificationMessageFormatterTest` | unit, parameterised | Wording and unit for every condition, one decimal with a dot |
| `NotificationChannelFactoryTest` | unit | Right channel type and target, new object per call, bad targets rejected |
| `WebhookNotificationChannelTest` | **WireMock** (real HTTP) | JSON body incl. ISO dates, 500 → delivery failure, timeout → delivery failure |
| `EmailNotificationChannelTest` | unit (mocked JavaMailSender) | From/to/subject/text; SMTP failure → delivery failure |
| `NotificationServiceTest` | unit (Mockito) | SENT on success; FAILED saved and rethrown; later attempt reuses the row and counts |
| `NotificationTest` | unit | Data copied from the alert; long errors cut to column size |
| `AlertConsumerTest` | unit | Delivers new alerts, skips SENT ones |
| `NotificationQueryControllerTest` | `@WebMvcTest` | JSON shape, missing `userId` → 400 |
| `NotifierIT` | Testcontainers Postgres + RabbitMQ + WireMock | Published twice → exactly one POST and one attempt; failing webhook → 3 attempts, FAILED row, message in the DLQ; console alert without target |

Result on the development machine: **25 new unit tests passed (162 in total), including the WireMock
webhook tests. The 3 new integration tests were skipped (13 in total) because no Docker is installed.**

## 6. Not verified yet

- `NotifierIT` and `docker compose up` (no Docker on this machine): especially the real SMTP path to
  Mailpit, and the Compose start-up chain notifier → alert-evaluator → subscription-api → weather-poller.
