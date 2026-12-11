# Class Diagram — `notifier`

| Package | Classes |
|---|---|
| `com.weatheralert.notifier` | `NotifierApplication` |
| `…notifier.messaging` | `AlertConsumer`, `RabbitTopologyConfig` |
| `…notifier.service` | `NotificationService`, `NotificationMessageFormatter` |
| `…notifier.channel` | `NotificationChannel`, `NotificationChannelFactory`, `ConsoleNotificationChannel`, `WebhookNotificationChannel`, `EmailNotificationChannel`, `NotificationContent`, `NotificationDeliveryException` |
| `…notifier.persistence` | `Notification`, `NotificationStatus`, `NotificationRepository` |
| `…notifier.web` | `NotificationQueryController` |
| `…notifier.config` | `NotifierProperties` |

```mermaid
classDiagram
    direction TB

    class AbstractMessageConsumer~T~ {
        <<abstract, from common>>
        +consume(T, String) void
        #process(T)* void
        #alreadyProcessed(T) boolean
    }

    class AlertConsumer {
        <<Component>>
        -NotificationService service
        -NotificationRepository repository
        +onMessage(AlertTriggeredMessage, String cid) void  RabbitListener notifier.alerts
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
        -RestClient.Builder restClientBuilder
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
        -Logger log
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
        -UUID alertId  unique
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
        +findByAlertId(UUID) Optional~Notification~
        +existsByAlertIdAndStatus(UUID, NotificationStatus) boolean
        +findByUserIdOrderByCreatedAtDesc(String) List~Notification~
    }

    class NotifierProperties {
        <<record, ConfigurationProperties notifier>>
        +String mailFrom
        +Duration webhookTimeout
    }

    class NotificationQueryController {
        <<RestController /api/notifications>>
        +byUser(String userId) List~Notification~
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
```

## Notes

- **Factory creates a new channel object per alert**, configured with that alert's target:
  ```
  switch (type) {
      case CONSOLE -> new ConsoleNotificationChannel();
      case WEBHOOK -> new WebhookNotificationChannel(restClientBuilder.build(), URI.create(target));
      case EMAIL   -> new EmailNotificationChannel(mailSender, properties.mailFrom(), target);
  }
  ```
  A `switch` over an enum: the compiler warns if a new `ChannelType` is not handled.
  Callers never use `new` on a channel and never know which shared dependencies each needs.
- The channels are **not Spring beans**. Only the factory is. That is why a factory is needed:
  the per-alert `target` is only known at runtime, so the channels cannot be singletons.
- **`NotificationService.deliver` flow:** find the existing notification by `alertId` (from an
  earlier failed attempt) or create a new one → `attempts++` → `channel.send` →
  `markSent` → save. On exception: `markFailed(msg)` → save → **rethrow**, so Spring AMQP retries
  and finally dead-letters.
- Webhook payload = the `AlertTriggeredMessage` JSON plus `subject` and `body`. Timeout from
  `NotifierProperties.webhookTimeout` (default 3 s). Non-2xx → `NotificationDeliveryException`.
