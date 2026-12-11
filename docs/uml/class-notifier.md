# Class Diagram — `notifier`

Matches the code of Step 5 (`notifier/src/main/java/com/weatheralert/notifier`).

| Package | Classes |
|---|---|
| `com.weatheralert.notifier` | `NotifierApplication` |
| `…notifier.config` | `NotifierProperties`, `ClockConfig` |
| `…notifier.messaging` | `AlertConsumer`, `RabbitTopologyConfig` |
| `…notifier.service` | `NotificationService`, `NotificationMessageFormatter` |
| `…notifier.channel` | `NotificationChannel`, `NotificationChannelFactory`, `ConsoleNotificationChannel`, `WebhookNotificationChannel`, `EmailNotificationChannel`, `NotificationContent`, `NotificationDeliveryException` |
| `…notifier.persistence` | `Notification`, `NotificationStatus`, `NotificationRepository` |
| `…notifier.web` | `NotificationQueryController`, `NotificationResponse` |

```mermaid
classDiagram
    direction TB

    class AbstractMessageConsumer~T~ {
        <<abstract, from common>>
        +consume(T, String) void
        #messageId(T)* String
        #process(T)* void
        #alreadyProcessed(T) boolean
    }

    class AlertConsumer {
        <<Component>>
        -NotificationService service
        -NotificationRepository repository
        +onMessage(AlertTriggeredMessage, String cid) void
        #messageId(AlertTriggeredMessage) String
        #alreadyProcessed(AlertTriggeredMessage) boolean
        #process(AlertTriggeredMessage) void
    }

    class NotificationService {
        <<Service>>
        -NotificationChannelFactory factory
        -NotificationMessageFormatter formatter
        -NotificationRepository repository
        -Clock clock
        +deliver(AlertTriggeredMessage) Notification
    }

    class NotificationMessageFormatter {
        <<Component>>
        +format(AlertTriggeredMessage) NotificationContent
    }

    class NotificationContent {
        <<record>>
        +String subject
        +String body
        +AlertTriggeredMessage alert
    }

    class NotificationChannelFactory {
        <<Component, Factory>>
        -RestClient webhookClient
        -JavaMailSender mailSender
        -NotifierProperties properties
        +create(ChannelType type, String target) NotificationChannel
    }

    class NotificationChannel {
        <<interface>>
        +type() ChannelType
        +send(NotificationContent) void
    }

    class ConsoleNotificationChannel {
        +send(NotificationContent) void
    }
    class WebhookNotificationChannel {
        -RestClient restClient
        -URI target
        +send(NotificationContent) void
    }
    class EmailNotificationChannel {
        -JavaMailSender mailSender
        -String from
        -String to
        +send(NotificationContent) void
    }

    class NotificationDeliveryException {
        <<RuntimeException>>
    }

    class Notification {
        <<Entity notification>>
        -UUID id
        -UUID alertId
        -String userId
        -ChannelType channel
        -String target
        -String subject
        -String body
        -NotificationStatus status
        -int attempts
        -String lastError
        -Instant createdAt
        -Instant sentAt
        +forAlert(AlertTriggeredMessage, Instant)$ Notification
        +startAttempt(String subject, String body) void
        +markSent(Instant) void
        +markFailed(String error) void
    }

    class NotificationStatus {
        <<enumeration>>
        SENT
        FAILED
    }

    class NotificationRepository {
        <<interface, Repository>>
        +findByAlertId(UUID) Optional
        +existsByAlertIdAndStatus(UUID, NotificationStatus) boolean
        +findByUserIdOrderByCreatedAtDesc(String) List
    }

    class NotifierProperties {
        <<record, ConfigurationProperties notifier>>
        +String mailFrom
        +Duration webhookTimeout
    }

    class NotificationQueryController {
        <<RestController /api/notifications>>
        +byUser(String userId) List
    }
    class NotificationResponse {
        <<record>>
        +from(Notification)$ NotificationResponse
    }

    AlertConsumer --|> AbstractMessageConsumer
    AlertConsumer --> NotificationService
    AlertConsumer --> NotificationRepository : idempotency check
    NotificationService --> NotificationChannelFactory
    NotificationService --> NotificationMessageFormatter
    NotificationService --> NotificationRepository
    NotificationMessageFormatter ..> NotificationContent : creates

    NotificationChannelFactory ..> NotificationChannel : creates
    NotificationChannelFactory --> NotifierProperties
    ConsoleNotificationChannel ..|> NotificationChannel
    WebhookNotificationChannel ..|> NotificationChannel
    EmailNotificationChannel ..|> NotificationChannel
    WebhookNotificationChannel ..> NotificationDeliveryException : throws
    EmailNotificationChannel ..> NotificationDeliveryException : throws

    NotificationRepository ..> Notification
    Notification --> NotificationStatus
    NotificationQueryController --> NotificationRepository
    NotificationQueryController ..> NotificationResponse
```

## Notes

- **Factory creates a new channel object per alert**, configured with that alert's target:
  ```
  return switch (type) {
      case CONSOLE -> new ConsoleNotificationChannel();
      case WEBHOOK -> new WebhookNotificationChannel(webhookClient, webhookUri(target));
      case EMAIL   -> new EmailNotificationChannel(mailSender, properties.mailFrom(), requireTarget(type, target));
  };
  ```
  A `switch` *expression* over an enum must cover every constant, or the code does not compile.
  The expensive, shared part (the `RestClient` with its timeouts) is built **once** in the factory's
  constructor; only the small channel object is new per alert.
- The channels are **not Spring beans**. Only the factory is. The per-alert `target` is only known at
  runtime, so the channels cannot be singletons (Factory, not Strategy).
- **`NotificationService.deliver`:** find the row of an earlier attempt by `alertId` or create one →
  `startAttempt` (`attempts++`) → `factory.create` → `channel.send` → `markSent` → save. On any
  exception: `markFailed(msg)` → save → **rethrow**, so Spring AMQP retries and finally dead-letters.
  Not `@Transactional`, so the FAILED row survives the exception and no DB connection is held during
  a slow send.
- **Idempotency:** `AlertConsumer.alreadyProcessed` = `existsByAlertIdAndStatus(alertId, SENT)`.
  `alert_id` is UNIQUE in the table, so there is one row per alert, whatever the number of attempts.
- **Webhook body:** `{"subject": …, "body": …, "alert": { …the full AlertTriggeredMessage… }}`.
  Timeout `notifier.webhook-timeout` (3 s). Non-2xx, timeout or connection error →
  `NotificationDeliveryException`.
- **E-mail:** plain text via `JavaMailSender` to Mailpit in Compose. JavaMail timeouts are set
  (3 s), and the actuator mail health check is off, so an SMTP outage does not mark the notifier DOWN.
