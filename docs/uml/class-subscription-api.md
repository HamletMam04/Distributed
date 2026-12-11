# Class Diagram — `subscription-api`

> Updated in Step 2 to match the implemented code. Changes from the Step 1 design:
> the separate `RuleChanged` application-event class was dropped (the service publishes the
> `RuleChangedEvent` contract record itself as the in-process event); `CorrelationIdFilter` and
> `ClockConfig` were added; the DB column is `condition_type`.

| Package | Classes |
|---|---|
| `com.weatheralert.subscription` | `SubscriptionApiApplication` |
| `…subscription.config` | `ClockConfig` |
| `…subscription.web` | `AlertRuleController`, `InternalCityController`, `CreateRuleRequest`, `UpdateRuleRequest`, `RuleResponse`, `GlobalExceptionHandler`, `CorrelationIdFilter` |
| `…subscription.web.validation` | `ValidChannelTarget`, `ChannelTargetValidator`, `HasChannelTarget` |
| `…subscription.service` | `AlertRuleService`, `RuleNotFoundException` |
| `…subscription.domain` | `AlertRule` |
| `…subscription.persistence` | `AlertRuleRepository` |
| `…subscription.messaging` | `RuleEventPublisher`, `RabbitConfig` |

```mermaid
classDiagram
    direction TB

    class CorrelationIdFilter {
        <<Component, OncePerRequestFilter>>
        #doFilterInternal(request, response, chain) void
    }

    class AlertRuleController {
        <<RestController /api/rules>>
        -AlertRuleService service
        +create(CreateRuleRequest) ResponseEntity~RuleResponse~
        +listByUser(String userId) List~RuleResponse~
        +get(UUID id) RuleResponse
        +update(UUID id, UpdateRuleRequest) RuleResponse
        +delete(UUID id) ResponseEntity~Void~
    }

    class InternalCityController {
        <<RestController /internal>>
        -AlertRuleRepository repository
        +activeCities() List~String~
    }

    class HasChannelTarget {
        <<interface>>
        +channel() ChannelType
        +channelTarget() String
    }

    class CreateRuleRequest {
        <<record, ValidChannelTarget>>
        +String userId  NotBlank
        +String city  NotBlank
        +Condition condition  NotNull
        +Double threshold  NotNull
        +ChannelType channel  NotNull
        +String channelTarget
    }

    class UpdateRuleRequest {
        <<record, ValidChannelTarget>>
        +String city  NotBlank
        +Condition condition  NotNull
        +Double threshold  NotNull
        +ChannelType channel  NotNull
        +String channelTarget
        +Boolean active
        +activeOrDefault() boolean
    }

    class RuleResponse {
        <<record>>
        +UUID id
        +String userId
        +String city
        +Condition condition
        +double threshold
        +ChannelType channel
        +String channelTarget
        +boolean active
        +long version
        +Instant createdAt
        +Instant updatedAt
        +from(AlertRule)$ RuleResponse
    }

    class ChannelTargetValidator {
        <<ConstraintValidator>>
        +isValid(HasChannelTarget, ConstraintValidatorContext) boolean
    }

    class GlobalExceptionHandler {
        <<RestControllerAdvice, ResponseEntityExceptionHandler>>
        +handleNotFound(RuleNotFoundException) ProblemDetail
        +handleConflict(OptimisticLockingFailureException) ProblemDetail
        #handleMethodArgumentNotValid(...) ResponseEntity
        #handleExceptionInternal(...) ResponseEntity
    }

    class AlertRuleService {
        <<Service, Transactional>>
        -AlertRuleRepository repository
        -ApplicationEventPublisher events
        -Clock clock
        +create(CreateRuleRequest) AlertRule
        +findByUser(String userId) List~AlertRule~
        +get(UUID id) AlertRule
        +update(UUID id, UpdateRuleRequest) AlertRule
        +delete(UUID id) void
        -toEvent(AlertRule, RuleChangeType, long version) RuleChangedEvent
    }

    class RuleNotFoundException {
        <<RuntimeException>>
    }

    class AlertRule {
        <<Entity alert_rule>>
        -UUID id
        -String userId
        -String city
        -String cityKey
        -Condition condition
        -double threshold
        -ChannelType channel
        -String channelTarget
        -boolean active
        -Long version  Version
        -Instant createdAt
        -Instant updatedAt
        +update(city, condition, threshold, channel, target, active, Instant) void
        +normalizeCityKey(String)$ String
    }

    class AlertRuleRepository {
        <<interface, Repository>>
        +findByUserIdOrderByCreatedAtAsc(String) List~AlertRule~
        +findDistinctActiveCityKeys() List~String~
    }
    class JpaRepository {
        <<interface, Spring Data>>
    }

    class RuleChangedEvent {
        <<record, from common>>
    }

    class RuleEventPublisher {
        <<Component, Publisher>>
        -RabbitTemplate rabbitTemplate
        +publish(RuleChangedEvent) void  TransactionalEventListener AFTER_COMMIT
    }

    class RabbitConfig {
        <<Configuration>>
        +rulesExchange() TopicExchange
        +jsonMessageConverter(ObjectMapper) MessageConverter
        +publisherFeedback() RabbitTemplateCustomizer
    }

    CorrelationIdFilter ..> AlertRuleController : wraps every request
    AlertRuleController --> AlertRuleService
    AlertRuleController ..> CreateRuleRequest
    AlertRuleController ..> UpdateRuleRequest
    AlertRuleController ..> RuleResponse
    CreateRuleRequest ..|> HasChannelTarget
    UpdateRuleRequest ..|> HasChannelTarget
    ChannelTargetValidator ..> HasChannelTarget : validates
    InternalCityController --> AlertRuleRepository
    AlertRuleService --> AlertRuleRepository
    AlertRuleService ..> RuleChangedEvent : publishes in-process
    AlertRuleService ..> RuleNotFoundException : throws
    AlertRuleRepository --|> JpaRepository
    AlertRuleRepository ..> AlertRule : manages
    RuleEventPublisher ..> RuleChangedEvent : listens, sends to RabbitMQ
    RuleEventPublisher ..> RabbitConfig : uses exchange
    GlobalExceptionHandler ..> RuleNotFoundException
```

## Notes

- **Two-step publishing.** `AlertRuleService` publishes the `RuleChangedEvent` as an
  *in-process* Spring event. `RuleEventPublisher` receives it **only after the DB transaction
  commits** (`@TransactionalEventListener(phase = AFTER_COMMIT)`) and only then sends it to
  RabbitMQ. A rolled-back change is never announced.
- **Versions in events:** create → 0, each update → +1 (JPA `@Version`, read after
  `saveAndFlush`), delete → last version **+ 1**, so a delete is always newer than the last
  update for the evaluator's "apply only if newer" check.
- **`ChannelTargetValidator` rules:** CONSOLE → target must be empty. WEBHOOK → absolute
  `http`/`https` URI with a host. EMAIL → `x@y.z` shape. The violation is attached to the
  `channelTarget` property.
- `findDistinctActiveCityKeys()` is a JPQL `@Query`; there is a partial index on
  `city_key WHERE active`.
- `UpdateRuleRequest` is a full replacement (PUT). `active` defaults to `true` if omitted.
- Broker failure after commit is **logged, not thrown**: the user's change did succeed. This
  is the documented dual-write limitation (architecture §13.1).
