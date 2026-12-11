# Class Diagram — `common` module

A plain Java library (a jar with no Spring Boot application). It holds **only** wire contracts
and messaging infrastructure. Its only compile dependency is `slf4j-api`; the services bring
Jackson and Spring themselves (records need no Jackson annotations).

| Package | Contents |
|---|---|
| `com.weatheralert.common.message` | Records and enums that travel over RabbitMQ, plus `CityKeys` (the shared city-key rule, added in Step 4) |
| `com.weatheralert.common.messaging` | Exchange/queue/routing-key names, header names, Template Method consumer base |

```mermaid
classDiagram
    direction LR

    class WeatherReadingMessage {
        <<record>>
        +UUID messageId
        +String cityKey
        +String resolvedName
        +double latitude
        +double longitude
        +double temperatureC
        +double windSpeedKmh
        +double precipitationMm
        +double humidityPct
        +Instant observedAt
        +Instant polledAt
    }

    class RuleChangedEvent {
        <<record>>
        +UUID eventId
        +RuleChangeType type
        +UUID ruleId
        +long version
        +String userId
        +String cityKey
        +Condition condition
        +double threshold
        +ChannelType channel
        +String channelTarget
        +boolean active
        +Instant occurredAt
    }

    class AlertTriggeredMessage {
        <<record>>
        +UUID alertId
        +UUID ruleId
        +String userId
        +String cityKey
        +String resolvedName
        +Condition condition
        +double threshold
        +double actualValue
        +ChannelType channel
        +String channelTarget
        +Instant observedAt
        +Instant triggeredAt
        +routingKey() String
    }

    class Condition {
        <<enumeration>>
        TEMPERATURE_ABOVE
        TEMPERATURE_BELOW
        WIND_SPEED_ABOVE
        PRECIPITATION_ABOVE
        HUMIDITY_ABOVE
        +unit() String
    }

    class ChannelType {
        <<enumeration>>
        CONSOLE
        WEBHOOK
        EMAIL
    }

    class RuleChangeType {
        <<enumeration>>
        CREATED
        UPDATED
        DELETED
        +routingKey() String
    }

    class MessagingNames {
        <<final>>
        +String RULES_EXCHANGE$
        +String READINGS_EXCHANGE$
        +String ALERTS_EXCHANGE$
        +String DEAD_LETTER_EXCHANGE$
        +String EVALUATOR_RULES_QUEUE$
        +String EVALUATOR_READINGS_QUEUE$
        +String NOTIFIER_ALERTS_QUEUE$
        +readingKey(String cityKey)$ String
        +dlq(String queue)$ String
    }

    class MessageHeaders {
        <<final>>
        +String HTTP_CORRELATION_ID$
        +String AMQP_CORRELATION_ID$
        +String MDC_CORRELATION_ID$
    }

    class CityKeys {
        <<final>>
        +normalize(String city)$ String
    }

    class AbstractMessageConsumer~T~ {
        <<abstract>>
        #Logger log
        +consume(T payload, String correlationId) void
        #messageId(T payload)* String
        #process(T payload)* void
        #alreadyProcessed(T payload) boolean
        #onProcessed(T payload) void
    }

    RuleChangedEvent --> RuleChangeType
    RuleChangedEvent --> Condition
    RuleChangedEvent --> ChannelType
    AlertTriggeredMessage --> Condition
    AlertTriggeredMessage --> ChannelType
    AbstractMessageConsumer ..> MessageHeaders : MDC key
```

## Notes

- **`AbstractMessageConsumer.consume(...)` is `final`.** It is the *template method*:
  1. put `correlationId` into MDC,
  2. `if (alreadyProcessed(payload))` → log "duplicate" and return *(hook, default `false`)*,
  3. `process(payload)` *(abstract, the subclass's real work)*,
  4. `onProcessed(payload)` *(hook, default no-op)*,
  5. log duration and remove the MDC key in `finally`.

  Exceptions are **not** caught. They propagate to Spring AMQP so the retry → DLQ policy applies.
  Subclasses put `@RabbitListener` on their own method, which simply calls `consume(...)`.
  The listener annotation stays in service code, where the queue configuration is.
- `AlertTriggeredMessage.routingKey()` → `"alert." + channel + "." + condition` (lower-case).
  Producer logic lives next to the contract, so the routing-key format is defined only once.
- `Condition.unit()` → `"°C"`, `"km/h"`, `"mm"`, `"%"`. Used by the notifier formatter.
- `CityKeys.normalize("  New   York ")` → `"new york"`. Used by subscription-api (rule city key) and
  weather-poller (tracked cities, `GET /api/readings/latest?city=`). One definition, so the services
  can never disagree on what "the same city" means.
- Members marked `$` are static. Members marked `*` are abstract.
