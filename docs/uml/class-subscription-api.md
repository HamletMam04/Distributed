# Class Diagram — `subscription-api`

| Package | Classes |
|---|---|
| `com.weatheralert.subscription` | `SubscriptionApiApplication` |
| `…subscription.web` | `AlertRuleController`, `InternalCityController`, `CreateRuleRequest`, `UpdateRuleRequest`, `RuleResponse`, `GlobalExceptionHandler` |
| `…subscription.web.validation` | `ValidChannelTarget`, `ChannelTargetValidator`, `HasChannelTarget` |
| `…subscription.service` | `AlertRuleService`, `RuleNotFoundException`, `RuleChanged` |
| `…subscription.domain` | `AlertRule` |
| `…subscription.persistence` | `AlertRuleRepository` |
| `…subscription.messaging` | `RuleEventPublisher`, `RabbitConfig` |

```mermaid
classDiagram
    direction TB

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
        +String city
        +Condition condition
        +Double threshold
        +ChannelType channel
        +String channelTarget
        +Boolean active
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
        <<RestControllerAdvice>>
        +handleNotFound(RuleNotFoundException) ProblemDetail
        +handleValidation(MethodArgumentNotValidException) ProblemDetail
        +handleConflict(OptimisticLockingFailureException) ProblemDetail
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
    }

    class RuleChanged {
        <<record, Spring application event>>
        +RuleChangeType type
        +AlertRule snapshot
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
        -long version  Version
        -Instant createdAt
        -Instant updatedAt
        +normalizeCityKey(String)$ String
        +applyUpdate(UpdateRuleRequest, Instant) void
    }

    class AlertRuleRepository {
        <<interface, Repository>>
        +findByUserId(String) List~AlertRule~
        +findDistinctActiveCityKeys() List~String~
    }
    class JpaRepository {
        <<interface, Spring Data>>
    }

    class RuleEventPublisher {
        <<Component, Publisher>>
        -RabbitTemplate rabbitTemplate
        +on(RuleChanged) void  TransactionalEventListener AFTER_COMMIT
        -toMessage(RuleChanged) RuleChangedEvent
    }

    class RabbitConfig {
        <<Configuration>>
        +rulesExchange() TopicExchange
        +messageConverter() Jackson2JsonMessageConverter
        +rabbitTemplate(ConnectionFactory) RabbitTemplate
    }

    AlertRuleController --> AlertRuleService
    AlertRuleController ..> CreateRuleRequest
    AlertRuleController ..> UpdateRuleRequest
    AlertRuleController ..> RuleResponse
    CreateRuleRequest ..|> HasChannelTarget
    UpdateRuleRequest ..|> HasChannelTarget
    ChannelTargetValidator ..> HasChannelTarget : validates
    InternalCityController --> AlertRuleRepository
    AlertRuleService --> AlertRuleRepository
    AlertRuleService ..> RuleChanged : publishes in-process
    AlertRuleService ..> RuleNotFoundException : throws
    AlertRuleRepository --|> JpaRepository
    AlertRuleRepository ..> AlertRule : manages
    RuleEventPublisher ..> RuleChanged : listens
    RuleEventPublisher ..> RabbitConfig : uses exchange
    GlobalExceptionHandler ..> RuleNotFoundException
```

## Notes

- **Two-step publishing.** `AlertRuleService` publishes an *in-process* Spring event
  `RuleChanged`. `RuleEventPublisher` receives it **only after the DB transaction commits**
  (`@TransactionalEventListener(phase = AFTER_COMMIT)`) and only then sends to RabbitMQ.
  So a rolled-back change is never announced.
- **`ChannelTargetValidator` rules:** CONSOLE → target must be null/blank. WEBHOOK → must
  parse as an absolute `http`/`https` URI. EMAIL → must match the Bean Validation e-mail format.
  It validates an interface (`HasChannelTarget`), so one validator serves both request records.
- `findDistinctActiveCityKeys()` is a `@Query("select distinct r.cityKey from AlertRule r where r.active = true")`.
- `UpdateRuleRequest` fields are **required** (full replacement with PUT). `active` defaults to `true` if null.
