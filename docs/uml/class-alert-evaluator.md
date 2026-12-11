# Class Diagram — `alert-evaluator`

Matches the code of Step 3 (`alert-evaluator/src/main/java/com/weatheralert/evaluator`).

| Package | Classes |
|---|---|
| `com.weatheralert.evaluator` | `AlertEvaluatorApplication` |
| `…evaluator.config` | `ClockConfig` |
| `…evaluator.messaging` | `ReadingConsumer`, `RuleEventConsumer`, `AlertPublisher`, `AlertPublishException`, `RabbitTopologyConfig` |
| `…evaluator.service` | `RuleEvaluationService`, `RuleReplicaService`, `AlertIdGenerator`, `EvaluationResult` |
| `…evaluator.strategy` | `ConditionEvaluator`, `ConditionEvaluatorRegistry`, 5 concrete evaluators |
| `…evaluator.persistence` | `RuleReplica`, `RuleReplicaRepository`, `TriggeredAlert`, `TriggeredAlertRepository` |
| `…evaluator.web` | `AlertQueryController`, `AlertResponse` |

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

    class ReadingConsumer {
        <<Component>>
        -RuleEvaluationService evaluation
        +onMessage(WeatherReadingMessage, String cid) void
        #messageId(WeatherReadingMessage) String
        #process(WeatherReadingMessage) void
    }

    class RuleEventConsumer {
        <<Component>>
        -RuleReplicaService replicas
        +onMessage(RuleChangedEvent, String cid) void
        #messageId(RuleChangedEvent) String
        #alreadyProcessed(RuleChangedEvent) boolean
        #process(RuleChangedEvent) void
    }

    class RuleReplicaService {
        <<Service, Transactional>>
        -RuleReplicaRepository repository
        -Clock clock
        +isStale(RuleChangedEvent) boolean
        +apply(RuleChangedEvent) void
    }

    class RuleEvaluationService {
        <<Service, Transactional>>
        -RuleReplicaRepository rules
        -TriggeredAlertRepository alerts
        -ConditionEvaluatorRegistry registry
        -AlertPublisher publisher
        -AlertIdGenerator ids
        -Clock clock
        +evaluate(WeatherReadingMessage) EvaluationResult
        -fire(RuleReplica, WeatherReadingMessage, double) void
    }

    class EvaluationResult {
        <<record>>
        int rulesChecked
        int alertsFired
        int rearmed
    }

    class AlertIdGenerator {
        <<Component>>
        +alertId(UUID ruleId, UUID readingMessageId) UUID
    }

    class ConditionEvaluator {
        <<interface, Strategy>>
        +condition() Condition
        +actualValue(WeatherReadingMessage) double
        +isMet(double actual, double threshold) boolean
    }
    class TemperatureAboveEvaluator
    class TemperatureBelowEvaluator
    class WindSpeedAboveEvaluator
    class PrecipitationAboveEvaluator
    class HumidityAboveEvaluator

    class ConditionEvaluatorRegistry {
        <<Component>>
        -Map byCondition
        +ConditionEvaluatorRegistry(List evaluators)
        +forCondition(Condition) ConditionEvaluator
    }

    class AlertPublisher {
        <<Component, Publisher>>
        -RabbitTemplate rabbitTemplate
        -Duration confirmTimeout
        +publish(AlertTriggeredMessage) void
    }

    class AlertPublishException {
        <<RuntimeException>>
    }

    class RabbitTopologyConfig {
        <<Configuration>>
        +deadLetterExchange() Declarables
        +rulesTopology() Declarables
        +readingsTopology() Declarables
        +alertsExchange() TopicExchange
        +jsonMessageConverter(ObjectMapper) MessageConverter
        +messageRecoverer() MessageRecoverer
        +returnsLogger() RabbitTemplateCustomizer
    }

    class RuleReplica {
        <<Entity rule_replica>>
        -UUID ruleId
        -String userId
        -String cityKey
        -Condition condition
        -double threshold
        -ChannelType channel
        -String channelTarget
        -boolean active
        -boolean deleted
        -long sourceVersion
        -boolean currentlyTriggered
        -Instant updatedAt
        +fromEvent(RuleChangedEvent, Instant) RuleReplica
        +applyEvent(RuleChangedEvent, Instant) void
        +isStale(long version) boolean
        +markTriggered() void
        +rearm() void
    }

    class TriggeredAlert {
        <<Entity triggered_alert>>
        -UUID alertId
        -UUID ruleId
        -String userId
        -String cityKey
        -String resolvedName
        -Condition condition
        -double threshold
        -double actualValue
        -UUID readingMessageId
        -Instant observedAt
        -Instant triggeredAt
        +TriggeredAlert(UUID, RuleReplica, WeatherReadingMessage, double, Instant)
        +toMessage(RuleReplica) AlertTriggeredMessage
    }

    class RuleReplicaRepository {
        <<interface, Repository>>
        +findByCityKeyAndActiveTrue(String) List
    }
    class TriggeredAlertRepository {
        <<interface, Repository>>
        +findByUserIdOrderByTriggeredAtDesc(String) List
    }

    class AlertQueryController {
        <<RestController /api/alerts>>
        +byUser(String userId) List
    }
    class AlertResponse {
        <<record>>
        +from(TriggeredAlert) AlertResponse
    }

    ReadingConsumer --|> AbstractMessageConsumer
    RuleEventConsumer --|> AbstractMessageConsumer
    ReadingConsumer --> RuleEvaluationService
    RuleEventConsumer --> RuleReplicaService
    RuleReplicaService --> RuleReplicaRepository

    RuleEvaluationService --> RuleReplicaRepository
    RuleEvaluationService --> TriggeredAlertRepository
    RuleEvaluationService --> ConditionEvaluatorRegistry
    RuleEvaluationService --> AlertPublisher
    RuleEvaluationService --> AlertIdGenerator
    RuleEvaluationService ..> EvaluationResult
    AlertPublisher ..> AlertPublishException

    ConditionEvaluatorRegistry o-- "5" ConditionEvaluator
    TemperatureAboveEvaluator ..|> ConditionEvaluator
    TemperatureBelowEvaluator ..|> ConditionEvaluator
    WindSpeedAboveEvaluator ..|> ConditionEvaluator
    PrecipitationAboveEvaluator ..|> ConditionEvaluator
    HumidityAboveEvaluator ..|> ConditionEvaluator

    RuleReplicaRepository ..> RuleReplica
    TriggeredAlertRepository ..> TriggeredAlert
    AlertQueryController --> TriggeredAlertRepository
    AlertQueryController ..> AlertResponse
```

## Notes

- **Strategy implementations are tiny on purpose**, e.g. `TemperatureAboveEvaluator`:
  `condition()` → `TEMPERATURE_ABOVE`, `actualValue(r)` → `r.temperatureC()`,
  `isMet(a, t)` → `a > t`. "Above" and "below" are **strict**: equal to the threshold
  does not fire. Unit tests cover the boundary.
- **Registry fails fast.** Its constructor receives all `ConditionEvaluator` beans from
  Spring and builds an `EnumMap`. If any `Condition` value has no evaluator, or two evaluators
  claim the same one, the application **refuses to start**.
- **Edge-trigger logic in `RuleEvaluationService.evaluate`:**
  `met && !currentlyTriggered` → `fire(...)` + `markTriggered()`.
  `!met && currentlyTriggered` → `rearm()`. Otherwise nothing.
- **`fire` = save `TriggeredAlert` + `AlertPublisher.publish`**, inside the same transaction.
  The publisher waits for the broker's confirm and throws `AlertPublishException` without one, so
  the transaction rolls back and the reading is retried (a duplicate, never a lost alert).
- `AlertIdGenerator.alertId` = `UUID.nameUUIDFromBytes((ruleId + ":" + readingId).getBytes(UTF_8))`.
  Same input, same id (architecture §6.6).
- `RuleEventConsumer.alreadyProcessed` → `RuleReplicaService.isStale(event)`
  (`event.version <= replica.sourceVersion`). `apply` checks again, so it is correct on its own.
- `RuleReplica.applyEvent` resets `currentlyTriggered` when `cityKey`, `condition` or
  `threshold` changed, or when the rule was switched back on. A channel-only change keeps it.
- **DELETED → tombstone:** `deleted = true`, `active = false`, version kept. A late older event
  is then recognised as stale instead of re-creating the rule (architecture §4.3).
- `AlertQueryController` returns `AlertResponse` records, not entities, so the API shape is
  independent of the table.
