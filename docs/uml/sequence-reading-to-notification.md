# Sequence Diagrams

1. **Rule creation**: the precondition for any alert (REST + rule event).
2. **Main flow: reading → alert → notification**: the full asynchronous pipeline.
3. **Failure paths**: Open-Meteo outage and webhook failure → DLQ.

`cid` = correlation id. It travels in the `X-Correlation-Id` HTTP header and the
`x-correlation-id` AMQP header.

## 1. Rule creation (UC-01)

```mermaid
sequenceDiagram
    autonumber
    actor U as User
    box rgb(235,245,255) gateway
        participant GW as GatewayRoutesConfig
    end
    box rgb(235,255,235) subscription-api
        participant C as AlertRuleController
        participant S as AlertRuleService
        participant R as AlertRuleRepository
        participant P as RuleEventPublisher
    end
    participant MQ as RabbitMQ
    box rgb(255,245,230) alert-evaluator
        participant RC as RuleEventConsumer
        participant RS as RuleReplicaService
    end

    U->>GW: POST /api/rules {userId, city, condition, threshold, channel, target}
    GW->>GW: add X-Correlation-Id if missing
    GW->>C: POST /api/rules (forwarded)
    C->>C: @Valid → Bean Validation + @ValidChannelTarget
    alt invalid input
        C-->>U: 400 ProblemDetail
    else valid
        C->>S: create(request)
        S->>R: save(AlertRule with cityKey = "berlin")
        R-->>S: saved (version 0)
        S->>S: saveAndFlush (version 0), publish in-process RuleChangedEvent(CREATED)
        S-->>C: AlertRule
        Note over S,P: transaction COMMITS here
        P->>MQ: publish RuleChangedEvent → subscription.rules / rule.created
        C-->>GW: 201 Created + Location
        GW-->>U: 201 Created
        MQ-)RC: deliver (queue alert-evaluator.rules)
        RC->>RS: apply(event)
        RS->>RS: event.version > replica.sourceVersion ? insert/update (DELETED → tombstone) : ignore
        RC-->>MQ: ack
    end
```

## 2. Main flow: reading → alert → notification (UC-05, UC-06, UC-07)

```mermaid
sequenceDiagram
    autonumber
    box rgb(240,240,255) weather-poller
        participant J as WeatherPollingJob
        participant PS as PollingService
        participant SC as SubscriptionApiClient
        participant WP as ResilientWeatherProvider
        participant OA as OpenMeteoWeatherAdapter
        participant PDB as poller_db
        participant RP as ReadingPublisher
    end
    participant SA as subscription-api
    participant OM as Open-Meteo
    participant MQ as RabbitMQ
    box rgb(255,245,230) alert-evaluator
        participant RC as ReadingConsumer
        participant ES as RuleEvaluationService
        participant REG as ConditionEvaluatorRegistry
        participant EDB as evaluator_db
        participant AP as AlertPublisher
    end
    box rgb(245,235,255) notifier
        participant AC as AlertConsumer
        participant NS as NotificationService
        participant F as NotificationChannelFactory
        participant CH as WebhookNotificationChannel
        participant NDB as notifier_db
    end
    participant H as Webhook endpoint

    J->>PS: pollAll()  [new cid]
    PS->>SC: activeCityKeys()
    SC->>SA: GET /internal/cities
    SA-->>SC: ["berlin"]
    SC->>PDB: upsert tracked_city(berlin)
    SC-->>PS: ["berlin"]
    loop for each city key
        PS->>PDB: find tracked_city (lat/lon cached?)
        opt not yet geocoded
            PS->>OM: GET geocoding /v1/search?name=berlin (via OpenMeteoGeocodingAdapter)
            OM-->>PS: Berlin 52.52, 13.41
            PS->>PDB: save coordinates
        end
        PS->>WP: currentWeather(GeoLocation)
        WP->>OA: CircuitBreaker(Retry(currentWeather))
        OA->>OM: GET /v1/forecast?latitude=52.52&longitude=13.41&current=...
        OM-->>OA: JSON {current: {temperature_2m: 32.4, ...}}
        OA-->>WP: WeatherSnapshot (our model)
        WP-->>PS: WeatherSnapshot
        PS->>PDB: save weather_reading (id = messageId)
        PS->>RP: publish(WeatherReadingMessage)
        RP->>MQ: weather.readings / reading.berlin  [x-correlation-id]
    end

    MQ-)RC: deliver (queue alert-evaluator.readings)
    RC->>RC: Template Method: setMdc → alreadyProcessed? → process
    RC->>ES: evaluate(reading)
    ES->>EDB: findByCityKeyAndActiveTrue("berlin")
    EDB-->>ES: [rule 41b7: TEMPERATURE_ABOVE 30, currentlyTriggered=false]
    ES->>REG: forCondition(TEMPERATURE_ABOVE)
    REG-->>ES: TemperatureAboveEvaluator
    ES->>ES: actualValue(reading) → 32.4, isMet(32.4, 30.0) → true
    alt met AND not currentlyTriggered (rising edge)
        ES->>ES: alertId = UUID.nameUUIDFromBytes(ruleId + ":" + messageId)
        ES->>EDB: save TriggeredAlert
        ES->>AP: publish(AlertTriggeredMessage)
        AP->>MQ: weather.alerts / alert.webhook.temperature_above
        MQ-->>AP: publisher confirm (ack), awaited inside the transaction
        ES->>ES: markTriggered() (currentlyTriggered = true)
    else not met AND currentlyTriggered (falling edge)
        ES->>EDB: currentlyTriggered = false (re-arm)
    else no change
        Note over ES: nothing to do
    end
    Note over ES,EDB: transaction commits
    RC-->>MQ: ack

    MQ-)AC: deliver (queue notifier.alerts)
    AC->>NDB: alreadyProcessed? exists SENT notification with alertId
    alt duplicate
        AC-->>MQ: ack (skip)
    else new alert
        AC->>NS: deliver(alert)
        NS->>NDB: findByAlertId (row of an earlier failed attempt?)
        NS->>NS: NotificationMessageFormatter.format(alert), attempts++
        NS->>F: create(WEBHOOK, "http://.../hook")
        F-->>NS: new WebhookNotificationChannel(sharedRestClient, uri)
        NS->>CH: send(content)
        CH->>H: POST {subject, body, alert}
        H-->>CH: 200 OK
        NS->>NDB: save notification (status SENT)
        AC-->>MQ: ack
    end
```

## 3. Failure paths

```mermaid
sequenceDiagram
    autonumber
    participant PS as PollingService
    participant WP as ResilientWeatherProvider
    participant OM as Open-Meteo
    participant MQ as RabbitMQ
    participant AC as AlertConsumer (notifier)
    participant CH as WebhookNotificationChannel
    participant H as Webhook endpoint
    participant DLQ as notifier.alerts.dlq

    rect rgb(255,240,240)
    Note over PS,OM: A) Open-Meteo outage
    PS->>WP: currentWeather(berlin)
    loop Retry: up to 3 attempts, 500ms → 1s back-off
        WP->>OM: GET /v1/forecast
        OM-->>WP: 503 Service Unavailable
    end
    WP-->>PS: WeatherUnavailableException (circuit breaker records 1 failure)
    PS->>PS: log warning, skip berlin, continue with next city
    Note over WP: after ≥50% failures in the last 10 calls (min. 5) the circuit OPENS → calls fail fast for 60s
    end

    rect rgb(255,248,230)
    Note over MQ,DLQ: B) Webhook failure → dead-letter
    MQ-)AC: deliver alert
    loop Spring AMQP retry: 3 attempts (wait 1s, then 2s), each saved as FAILED with attempts++
        AC->>CH: send
        CH->>H: POST
        H-->>CH: 500 / timeout
        CH-->>AC: NotificationDeliveryException
        AC->>AC: save/update notification FAILED (attempts++, lastError)
    end
    AC-->>MQ: reject, requeue = false
    MQ->>DLQ: dead-letter via weather.dlx (x-death header)
    Note over DLQ: Operator inspects in RabbitMQ UI (UC-09)
    end
```
