# Component & Deployment Diagrams

## 1. Component diagram (logical)

Shows each service's main internal components and the interfaces between services.
Solid arrows are synchronous calls (REST/SMTP). Dashed arrows are asynchronous AMQP messages.

```mermaid
flowchart LR
    client(["Client<br/>(curl / Cucumber)"])
    om["Open-Meteo<br/>forecast + geocoding"]
    hook["Webhook endpoint"]

    subgraph GW["gateway :8080"]
        routes["GatewayRoutesConfig<br/>«API Gateway»"]
        corr["CorrelationIdFilterFunctions"]
    end

    subgraph SUB["subscription-api :8081"]
        ruleCtl["AlertRuleController"]
        cityCtl["InternalCityController"]
        ruleSvc["AlertRuleService"]
        ruleRepo[("AlertRuleRepository")]
        rulePub["RuleEventPublisher"]
    end

    subgraph POL["weather-poller :8082"]
        job["WeatherPollingJob<br/>@Scheduled"]
        pollSvc["PollingService"]
        subClient["SubscriptionApiClient<br/>«CB + fallback»"]
        resilient["ResilientWeatherProvider<br/>«Decorator, Retry+CB»"]
        omAdapter["OpenMeteoWeatherAdapter<br/>OpenMeteoGeocodingAdapter<br/>«Adapter»"]
        readPub["ReadingPublisher"]
        polRepo[("TrackedCity / WeatherReading<br/>repositories")]
    end

    subgraph MQ["RabbitMQ"]
        exRules{{"subscription.rules"}}
        exRead{{"weather.readings"}}
        exAlert{{"weather.alerts"}}
        dlx{{"weather.dlx → *.dlq"}}
    end

    subgraph EVA["alert-evaluator :8083"]
        ruleCons["RuleEventConsumer"]
        readCons["ReadingConsumer"]
        evalSvc["RuleEvaluationService"]
        registry["ConditionEvaluatorRegistry<br/>«Strategy»"]
        alertPub["AlertPublisher"]
        evaRepo[("RuleReplica / TriggeredAlert<br/>repositories")]
    end

    subgraph NOT["notifier :8084"]
        alertCons["AlertConsumer"]
        notSvc["NotificationService"]
        factory["NotificationChannelFactory<br/>«Factory»"]
        channels["Console / Webhook / Email<br/>NotificationChannel"]
        notRepo[("NotificationRepository")]
    end

    smtp["Mailpit SMTP"]

    client --> routes
    routes --> ruleCtl
    routes -.->|"history GETs"| POL & EVA & NOT
    ruleCtl --> ruleSvc --> ruleRepo
    ruleSvc --> rulePub
    cityCtl --> ruleRepo

    job --> pollSvc
    pollSvc --> subClient -->|"GET /internal/cities"| cityCtl
    pollSvc --> resilient --> omAdapter -->|HTTPS| om
    pollSvc --> polRepo
    pollSvc --> readPub

    rulePub -.->|"rule.*"| exRules
    readPub -.->|"reading.cityKey"| exRead
    exRules -.->|"alert-evaluator.rules"| ruleCons
    exRead -.->|"alert-evaluator.readings"| readCons
    ruleCons --> evaRepo
    readCons --> evalSvc --> registry
    evalSvc --> evaRepo
    evalSvc --> alertPub -.->|"alert.channel.condition"| exAlert
    exAlert -.->|"notifier.alerts"| alertCons
    alertCons --> notSvc --> factory --> channels
    notSvc --> notRepo
    channels -->|HTTP POST| hook
    channels -->|SMTP| smtp
```

## 2. Deployment diagram (Docker Compose)

Every box is a container on the single Compose network `weather-net`. Only the ports marked
PUBLISHED are reachable from the host. Every other port is reachable only inside the network.

```mermaid
flowchart TB
    subgraph HOST["Developer machine (Docker Engine)"]
        direction TB
        subgraph NET["docker network: weather-net"]
            direction TB

            gateway["gateway<br/>eclipse-temurin:21-jre<br/>:8080 PUBLISHED → host 8080"]

            subgraph APPS["Spring Boot services"]
                direction LR
                subapi["subscription-api<br/>:8081"]
                poller["weather-poller<br/>:8082"]
                evaluator["alert-evaluator<br/>:8083"]
                notifier["notifier<br/>:8084"]
            end

            subgraph DATA["Databases (one per service)"]
                direction LR
                sdb[("subscription-db<br/>postgres:16-alpine<br/>subscription_db")]
                pdb[("poller-db<br/>postgres:16-alpine<br/>poller_db")]
                edb[("evaluator-db<br/>postgres:16-alpine<br/>evaluator_db")]
                ndb[("notifier-db<br/>postgres:16-alpine<br/>notifier_db")]
            end

            rabbit["rabbitmq<br/>rabbitmq:4-management<br/>:5672 AMQP<br/>:15672 PUBLISHED → host (UI)"]
            mailpit["mailpit<br/>axllent/mailpit<br/>:1025 SMTP<br/>:8025 PUBLISHED → host (UI)"]
        end
    end
    internet(("Internet<br/>api.open-meteo.com<br/>geocoding-api.open-meteo.com"))

    gateway --> subapi & poller & evaluator & notifier
    subapi --> sdb
    poller --> pdb
    evaluator --> edb
    notifier --> ndb
    subapi & poller & evaluator & notifier <--> rabbit
    poller --> subapi
    poller -->|HTTPS 443| internet
    notifier -->|SMTP 1025| mailpit
```

### Test deployment (acceptance tests)

`acceptance-tests/docker-compose.acceptance.yml` is layered on top of `docker-compose.yml` by the Cucumber
module (Testcontainers `ComposeContainer`, local `docker compose`):

| Override | Effect |
|---|---|
| adds a `wiremock` container (`wiremock/wiremock:3.13.2`) | Stubs Open-Meteo **and** acts as the webhook receiver |
| `OPENMETEO_FORECASTBASEURL=http://wiremock:8080`, `OPENMETEO_GEOCODINGBASEURL=http://wiremock:8080` | Poller talks to WireMock instead of the Internet (dashes dropped: Spring relaxed binding) |
| `POLLER_INTERVAL=PT2S`, `POLLER_INITIALDELAY=PT2S` | Fast poll cycles so the scenarios finish quickly |
| `gateway`, RabbitMQ UI and Mailpit UI on **random** host ports (env `GATEWAY_PORTS=8080` etc., read by `docker-compose.yml`); `wiremock` too | Tests ask Docker for the port; no clash with a running dev stack |
| network `weather-acceptance-net` | Separate from the dev stack's `weather-net` |

```mermaid
flowchart LR
    tests(["Cucumber steps<br/>(test JVM)"])
    subgraph net["Docker network weather-acceptance-net"]
        gateway["gateway"]
        services["4 services + DBs + RabbitMQ"]
        wiremock["wiremock<br/>/v1/search, /v1/forecast, /hooks/*"]
    end
    tests -->|"REST, random port"| gateway
    tests -->|"admin API: stubs, received requests"| wiremock
    gateway --> services
    services -->|"poller: Open-Meteo calls"| wiremock
    services -->|"notifier: webhook POST"| wiremock
```
