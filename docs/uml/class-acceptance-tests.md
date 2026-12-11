# Class diagram: acceptance-tests

Test-only module (everything is in `src/test`). It drives the whole system from the outside, through the
gateway, like a real client. Walkthrough: [step-7-acceptance-tests.md](../steps/step-7-acceptance-tests.md).

| Package | Classes |
|---|---|
| `com.weatheralert.acceptance` | `AcceptanceIT` (JUnit Platform suite; the class Maven Failsafe runs) |
| `…acceptance.steps` | `Hooks`, `RuleSteps`, `AlertingSteps`, `ParameterTypes` |
| `…acceptance.support` | `SystemUnderTest`, `ScenarioContext`, `GatewayClient`, `FakeOpenMeteo`, `WebhookInbox` |
| `src/test/resources/features` | `01-rule-management.feature`, `02-end-to-end-alerting.feature`, `03-resilience.feature` |

```mermaid
classDiagram
    direction LR

    class AcceptanceIT {
        <<Suite>>
    }

    class Hooks {
        +startSystem()$
        +stopSystem()$
        +resetOutsideWorld()
        +deleteCreatedRules()
    }
    class RuleSteps {
        +createRule(user, city, condition, threshold, channel)
        +createRuleWithTarget(user, city, condition, threshold, channel, target)
        +existingRule(user, city, condition, threshold, channel)
        +responseStatusIs(int)
        +userHasRules(user, int, city)
    }
    class AlertingSteps {
        +openMeteoReports(double, city)
        +openMeteoFails(int)
        +pollerRunsOnce()
        +pollerRunsTwice()
        +pollerRunsTimes(int)
        +pollerTries(int)
        +webhookReceivesAlert(int, city, double)
        +webhookReceivesNoAlert()
        +webhookReceivesExactly(int)
        +userHasNotifications(user, int, status)
    }
    class ParameterTypes {
        +condition(String) Condition
        +channel(String) ChannelType
    }

    class SystemUnderTest {
        <<static>>
        -ComposeContainer compose$
        +start()$
        +stop()$
        +gatewayUrl()$ URI
        +wireMock()$ WireMock
        +wireMockInternalUrl()$ String
    }
    class ScenarioContext {
        -String suffix
        -List~String~ createdRuleIds
        +userId(String) String
        +ruleCreated(String)
        +lastResponse() Response
        +webhookUser() String
    }
    class GatewayClient {
        -RestClient http
        +post(path, body) Response
        +get(path, vars) Response
        +delete(path, vars) Response
    }
    class FakeOpenMeteo {
        +knowsCity(city, lat, lon)
        +reportsTemperature(double)
        +failsWith(int)
        +forecastRequestCount() int
    }
    class WebhookInbox {
        +acceptAll()
        +urlFor(userId) String
        +alertsFor(userId) List~JsonNode~
    }

    AcceptanceIT ..> Hooks : Cucumber glue
    Hooks ..> SystemUnderTest : start / stop
    Hooks --> ScenarioContext
    RuleSteps --> ScenarioContext
    AlertingSteps --> ScenarioContext
    RuleSteps --> GatewayClient
    RuleSteps --> WebhookInbox
    AlertingSteps --> GatewayClient
    AlertingSteps --> FakeOpenMeteo
    AlertingSteps --> WebhookInbox
    FakeOpenMeteo ..> SystemUnderTest : WireMock client
    WebhookInbox ..> SystemUnderTest : WireMock client
```

## Notes

- **One `ScenarioContext` per scenario.** Cucumber's PicoContainer creates it and passes the SAME instance
  to `Hooks`, `RuleSteps` and `AlertingSteps` (constructor injection). That is how a rule created in one
  step class is deleted by another.
- **`SystemUnderTest` is static on purpose.** Step objects are recreated for every scenario; the Docker
  stack must live from the first scenario to the last.
- **`FakeOpenMeteo` and `WebhookInbox` talk to the same WireMock container**, in two roles: as Open-Meteo
  (`/v1/search`, `/v1/forecast`) and as the webhook receiver (`/hooks/<userId>`).
- **`ParameterTypes`** lets steps receive `Condition` and `ChannelType` enums (from `common`) directly.
