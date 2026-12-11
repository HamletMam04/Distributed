# Class Diagram — `alert-evaluator`

| Package | Classes |
|---|---|
| `com.weatheralert.evaluator` | `AlertEvaluatorApplication` |
| `…evaluator.messaging` | `ReadingConsumer`, `RuleEventConsumer`, `AlertPublisher`, `RabbitTopologyConfig` |
| `…evaluator.service` | `RuleEvaluationService`, `RuleReplicaService`, `AlertIdGenerator` |
| `…evaluator.strategy` | `ConditionEvaluator`, `ConditionEvaluatorRegistry`, 5 concrete evaluators |
| `…evaluator.persistence` | `RuleReplica`, `RuleReplicaRepository`, `TriggeredAlert`, `TriggeredAlertRepository` |
| `…evaluator.web` | `AlertQueryController` |

```mermaid
classDiagram
    direction TB

    class AbstractMessageConsumer~T~ {
        <<abstract, from common>>
        +consume(T, String) void
        #process(T)* void
        #alreadyProcessed(T) boolean
    }

    class ReadingConsumer {
        <<Component>>
        -RuleEvaluationService evaluation
        +onMessage(WeatherReadingMessage, String cid) void  RabbitListener alert-evaluator.readings
        #messageId(WeatherReadingMessage) String
        #process(WeatherReadingMessage) void
    }

    class RuleEventConsumer {
        <<Component>>
        -RuleReplicaService replicas
        +onMessage(RuleChangedEvent, String cid) void  RabbitListener alert-evaluator.rules
        #messageId(RuleChangedEvent) String
        #process(RuleChangedEvent) void
        #alreadyProcessed(RuleChangedEvent) boolean
    }

    class RuleReplicaService {
        <<Service, Transactional>>
        -RuleReplicaRepository repository
        +apply(RuleChangedEvent) void
        +isStale(RuleChangedEvent) boolean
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
        -fire(RuleReplica, WeatherReadingMessage, double actual) void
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
        -Map~Condition, ConditionEvaluator~ byCondition
        +ConditionEvaluatorRegistry(List~ConditionEvaluator~)
        +forCondition(Condition) ConditionEvaluator
    }

    class AlertPublisher {
        <<Component, Publisher>>
        -RabbitTemplate rabbitTemplate
        +publish(AlertTriggeredMessage) void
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
        -long sourceVersion
        -boolean currentlyTriggered
        +applyEvent(RuleChangedEvent) void
        +markTriggered() void
        +rearm() void
    }

    class TriggeredAlert {
        <<Entity triggered_alert>>
        -UUID alertId
        -UUID ruleId
        -String userId
        -String cityKey
        -Condition condition
        -double threshold
        -double actualValue
        -UUID readingMessageId
        -Instant observedAt
        -Instant triggeredAt
        +toMessage(RuleReplica, String resolvedName) AlertTriggeredMessage
    }

    class RuleReplicaRepository {
        <<interface, Repository>>
        +findByCityKeyAndActiveTrue(String) List~RuleReplica~
    }
    class TriggeredAlertRepository {
        <<interface, Repository>>
        +findByUserIdOrderByTriggeredAtDesc(String) List~TriggeredAlert~
    }

    class AlertQueryController {
        <<RestController /api/alerts>>
        +byUser(String userId) List~TriggeredAlert~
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

    ConditionEvaluatorRegistry o-- "5" ConditionEvaluator
    TemperatureAboveEvaluator ..|> ConditionEvaluator
    TemperatureBelowEvaluator ..|> ConditionEvaluator
    WindSpeedAboveEvaluator ..|> ConditionEvaluator
    PrecipitationAboveEvaluator ..|> ConditionEvaluator
    HumidityAboveEvaluator ..|> ConditionEvaluator

    RuleReplicaRepository ..> RuleReplica
    TriggeredAlertRepository ..> TriggeredAlert
    AlertQueryController --> TriggeredAlertRepository
```

## Notes

- **Strategy implementations are tiny on purpose**, e.g. `TemperatureAboveEvaluator`:
  `condition()` → `TEMPERATURE_ABOVE`, `actualValue(r)` → `r.temperatureC()`,
  `isMet(a, t)` → `a > t`. "Above" and "below" are **strict**: equal to the threshold
  does not fire. Unit tests cover the boundary.
- **Registry fails fast.** Its constructor receives all `ConditionEvaluator` beans from
  Spring and builds an `EnumMap`. If any `Condition` value has no evaluator, or two evaluators
  claim the same one, the application **refuses to start**. A forgotten strategy is found at
  start-up, not at 3 a.m.
- **Edge-trigger logic in `RuleEvaluationService.evaluate`:**
  `met && !replica.currentlyTriggered` → `fire(...)` + `markTriggered()`.
  `!met && replica.currentlyTriggered` → `rearm()`. Otherwise nothing.
- `AlertIdGenerator.alertId` = `UUID.nameUUIDFromBytes((ruleId + ":" + readingId).getBytes(UTF_8))`.
  Same input, same id. This is the key to harmless duplicates (architecture §6.6).
- `RuleEventConsumer.alreadyProcessed` → `replicaService.isStale(event)`
  (`event.version <= replica.sourceVersion`).
- `RuleReplica.applyEvent` resets `currentlyTriggered` when `cityKey`, `condition` or
  `threshold` changed (a changed rule is effectively a new rule).
- `EvaluationResult` (record: `rulesChecked`, `alertsFired`, `rearmed`) is returned for logging and tests.
