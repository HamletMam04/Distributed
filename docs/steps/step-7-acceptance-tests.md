# Step 7 — Cucumber acceptance tests (code walkthrough)

**Goal of this step:** prove, in the language of the use cases, that the WHOLE system works. The
scenarios from `use-cases.md` §3 become executable `.feature` files. They run against all five
services in Docker, through the gateway, the way a real client uses the system. Only the outside world is
fake: WireMock plays Open-Meteo (so the weather can be chosen) and the webhook receiver (so we can see what
the user got).

This fulfils the last unmet hard requirement of the brief: **unit tests AND Cucumber acceptance tests**.

## 1. What was built

```
acceptance-tests/
  pom.xml                                  Cucumber 7.34.9 BOM, JUnit 5.14 (this module only), Testcontainers,
                                           WireMock client, Awaitility, spring-web; profile "acceptance"
  docker-compose.acceptance.yml            override: + wiremock, Open-Meteo URLs → wiremock, poll every 2 s,
                                           random host ports, own network name
  src/test/java/com/weatheralert/acceptance/
    AcceptanceIT                           @Suite: "run the Cucumber engine on package features"
    steps/Hooks                            BeforeAll: start stack; Before: reset WireMock; After: delete rules
    steps/RuleSteps                        create / reject / list rules via /api/rules
    steps/AlertingSteps                    set the weather, wait for poll cycles, check webhook + notifications
    steps/ParameterTypes                   {condition} → Condition enum, {channel} → ChannelType enum
    support/SystemUnderTest                ComposeContainer: docker compose up/down; gateway URL; WireMock client
    support/ScenarioContext                per-scenario state: unique user ids, created rules, last response
    support/GatewayClient                  RestClient that never throws on 4xx/5xx; JSON as JsonNode
    support/FakeOpenMeteo                  WireMock stubs for /v1/search and /v1/forecast
    support/WebhookInbox                   WireMock stub for /hooks/*; reads what the notifier posted
  src/test/resources/
    features/01-rule-management.feature        2 scenarios (UC-01..04)
    features/02-end-to-end-alerting.feature    3 scenarios (UC-05..07)
    features/03-resilience.feature             1 scenario  (UC-05 alternative flow)
    junit-platform.properties              lexical order, pretty + HTML report
    logback-test.xml                       short library logs

weather-poller/src/test/.../OpenMeteoContractIT   2 tests against the REAL Open-Meteo API (off by default)
```

Also changed: root `pom.xml` (module + `cucumber.version`), README, architecture §11,
component-deployment (test deployment), use-cases §3, new `docs/uml/class-acceptance-tests.md`.

## 2. How one scenario runs

Take "Heat alert is delivered to a webhook" from `02-end-to-end-alerting.feature`:

```gherkin
Given Open-Meteo reports 32.4 °C for "Berlin"
And user "alice" has a rule for "Berlin" with TEMPERATURE_ABOVE 30 via WEBHOOK
When the poller runs
Then within 30 seconds the webhook receives an alert for "Berlin" with value 32.4
And user "alice" has 1 notification with status SENT
```

0. **Once, before the first scenario** (`Hooks.startSystem`, `@BeforeAll`): `SystemUnderTest.start()` runs
   `docker compose -f docker-compose.yml -f acceptance-tests/docker-compose.acceptance.yml up --build`
   through Testcontainers and waits until the gateway's health check is green. Compose's
   `depends_on: condition: service_healthy` already starts everything in consumer-first order, so a healthy
   gateway means a healthy system. Then it asks Docker which random host ports the gateway and WireMock got.
1. **Before the scenario** (`Hooks.resetOutsideWorld`, `@Before`): WireMock forgets all stubs and recorded
   requests, then gets the defaults: Berlin can be geocoded, it is 10 °C, webhooks answer 200.
   PicoContainer creates a fresh `ScenarioContext`; in this scenario "alice" means e.g. `alice-3f9c2a1b`.
2. **`Open-Meteo reports 32.4 °C`** → `FakeOpenMeteo.reportsTemperature(32.4)` adds a newer
   `/v1/forecast` stub. In WireMock the most recently added matching stub wins.
3. **`user "alice" has a rule ... via WEBHOOK`** → `RuleSteps` POSTs to `<gateway>/api/rules` with
   `channelTarget = http://wiremock:8080/hooks/alice-3f9c2a1b`. That is the address the **notifier**
   will call inside the Docker network, not one the test JVM could use. The step asserts 201 and remembers
   the rule id (for cleanup) and the webhook user.
4. **`the poller runs`** → the poller has its own 2-second timer; a test cannot trigger it. So the step
   counts WireMock's `/v1/forecast` requests and waits until there is one more. That request proves a poll
   cycle happened after the rule existed.
5. Inside the system, without the test's help: poller → `weather.readings` → evaluator (32.4 > 30, first
   time true → alert) → `weather.alerts` → notifier → `POST http://wiremock:8080/hooks/alice-3f9c2a1b`.
6. **`within 30 seconds the webhook receives ...`** → Awaitility polls `WebhookInbox.alertsFor(user)` every
   0.5 s for up to 30 s and continues as soon as a request is there. Then it checks the `alert` part of
   the JSON: `cityKey` "berlin", `resolvedName` "Berlin", `actualValue` 32.4, the right user.
7. **`1 notification with status SENT`** → `GET <gateway>/api/notifications?userId=alice-3f9c2a1b`,
   again with Awaitility (the notifier writes `SENT` just after the webhook call returns).
8. **After the scenario** (`Hooks.deleteCreatedRules`, `@After`): `DELETE /api/rules/{id}`, so the poller
   stops polling Berlin for this rule and the evaluator turns its replica into a tombstone.
9. **Once, after the last scenario** (`@AfterAll`): `docker compose down -v`, which also removes the test
   databases' volumes.

## 3. Decisions taken in this step

| Decision | Why | Rejected alternative |
|---|---|---|
| **Run the real stack with Docker Compose** (Testcontainers `ComposeContainer`, local `docker compose`) | Same images, same wiring, same start order as the real deployment. An acceptance test of a distributed system should test the distribution. "Local" compose is needed to BUILD the images from the repository. | Start the Spring Boot apps in the test JVM: faster, but no Docker images, no Dockerfile, no network, so not the system the user runs. |
| **Override file instead of a second compose file** | Compose merges `-f a -f b`; the override holds only the five differences. The real deployment cannot drift away from what is tested. | A full copy `docker-compose.test.yml` (two files to keep in sync). |
| **Random host ports** for gateway, web UIs and WireMock (environment variables `GATEWAY_PORTS=8080` etc., read by `docker-compose.yml`; see §5, problem 3), own network name | A developer's running stack (fixed 8080, 15672, 8025, network `weather-net`) cannot clash with a test run. The test asks Docker for the mapped port. | Testcontainers' `withExposedService`: works through an extra "socat" container with legacy Docker links; publishing the ports is simpler. |
| **Start the stack once for all 6 scenarios** | Building and starting takes minutes. | Per-scenario restart: hours. |
| **Unique user id per scenario** (`ScenarioContext.userId`) + per-user webhook path + cleanup | The databases keep data between scenarios. With unique ids, "alice has 1 rule" and "the webhook received exactly 1 alert" can only count this scenario's data. | Wiping the databases between scenarios: needs SQL access to four databases from the test (breaks database-per-service) or a restart. |
| **"The poller runs N times" = wait for N more forecast requests** | The only honest outside signal of a poll cycle. With one city, a successful cycle sends exactly one forecast request. | `Thread.sleep(2000 × N)`: slow AND flaky. A test-only "poll now" endpoint: production code that exists only for tests. |
| **Awaitility `atMost` for "something arrives", `during` for "nothing arrives"** | Asynchronous results arrive "some time later". `atMost` continues as soon as the condition is true. `during(6 s)` demands that "no alert" stays true for three poll cycles; a single check right away would prove nothing. | Fixed sleeps. |
| **Lexical feature order, resilience last** (`cucumber.execution.order=lexical`, files `01-`..`03-`) | The outage scenario opens the poller's circuit breaker for 60 s. Any scenario after it that needs a real reading would wait for that, or time out. | Make the breaker's wait configurable only for tests (more config for one test); random order. |
| **Profile `acceptance`, off by default** | A normal `mvn verify` must stay fast and must not need Docker. Under the profile, a missing Docker daemon is an ERROR: "6 scenarios skipped, build green" would lie to whoever asked for them. | Always on (every build takes minutes); skip silently without Docker (the integration tests do this, but there the skip is visible per class). |
| **JUnit 5.14 in this module only** (`junit-jupiter.version` property) | Cucumber 7.34 is built against JUnit Platform 1.14; Boot 3.5 manages 5.12. The Boot parent reads this property, so overriding it in one module changes only that module. | Upgrade JUnit for every module (risk for the services' tests); an older Cucumber. |
| **`JsonNode` instead of the services' DTO classes** | The tests check the public JSON contract. With the services' Java classes on the classpath, a renamed field would be renamed in both places and the test would still pass. | Depend on the service modules. |
| **PicoContainer for step classes** | Three step classes need the same per-scenario state; Pico injects one `ScenarioContext` per scenario through the constructor. Tiny, no Spring context in the tests. | `cucumber-spring` (a Spring context just to share one object); static fields (state leaks between scenarios). |
| **`OpenMeteoContractIT` against the real API, opt-in** (`-Dexternal=true`) | The acceptance tests fake Open-Meteo, so they cannot notice if Open-Meteo changes its JSON. This test does. Off by default, because a normal build must not fail when someone else's server is slow. | No contract test; always on. |

### Changes compared with the Gherkin sketch (use-cases.md §3)

- Rejected rule: also checks that **no** rule was stored. No alert: also checks that **no** notification was recorded.
- Resilience: the rule is created **during** the outage. Otherwise the poller has no city and makes no
  requests at all, and "the poller runs" would wait forever. "Runs" became "tries to fetch the weather
  2 times", because a failing call is retried (up to 3 attempts per cycle), so 2 requests can be 1 cycle.

## 4. Tests in this step

| Test | Count | Runs where | Result on the development machine |
|---|---|---|---|
| Cucumber dry run (`-Dcucumber.execution.dry-run=true`): every step line matched to exactly one step definition, order 01 → 02 → 03 | 6 scenarios, 26 steps | no Docker needed | **passed** |
| Cucumber real run (`-Pacceptance`) | 6 scenarios | needs Docker | **passed**: 6/6, 0 failures, 4 min 10 s (stack start-up included). Without Docker it fails with "The acceptance tests need a running Docker daemon." (checked) |
| `OpenMeteoContractIT` (`-Dexternal=true`) | 2 | needs the Internet | **passed** against the real Open-Meteo API on 2026-12-11 |
| Full `mvn -B verify` (no profile, Docker running) | 170 unit tests + 15 ITs | — | **BUILD SUCCESS**: 170 unit tests and 13 ITs passed; 2 ITs skipped (need `-Dexternal=true`); acceptance-tests skipped (no profile) |

Commands:

```bash
# All acceptance scenarios (needs Docker; the first run builds 5 images and takes several minutes):
mvn -B verify -Pacceptance -pl acceptance-tests -am
# Only check that the feature files and step definitions fit together (no Docker):
mvn -B verify -Pacceptance -pl acceptance-tests -am -Dcucumber.execution.dry-run=true
# The real-API contract test:
mvn -B -pl weather-poller -am verify -Dexternal=true -Dit.test=OpenMeteoContractIT -Dfailsafe.failIfNoSpecifiedTests=false
```

The HTML report: `acceptance-tests/target/cucumber-report.html`.

## 5. The first run with Docker: what it found

Docker was installed after the code above was written. The first real run found five problems. Each is
fixed, and each fix has a comment in the code saying why.

| # | Where | Problem | Fix |
|---|---|---|---|
| 1 | `SubscriptionApiIT`, `WeatherPollerIT`, `AlertEvaluatorIT` (test code) | The test queue was an `AnonymousQueue`, which is **auto-delete**: RabbitMQ deletes it when its last consumer leaves. Every `rabbitTemplate.receive(queue, timeout)` is a consumer that leaves, so the first receive deleted the queue, and later tests failed with "404 no queue". | An exclusive, **non**-auto-delete queue with a random name: `new Queue("test.rules." + UUID, false, true, false)`. Still removed when the test's connection closes. |
| 2 | alert-evaluator `RabbitTopologyConfig` (**production code**) | `new Declarables(ExchangeBuilder...build())`: `build()` is generic, so with one argument the compiler chose `Declarables(Collection<?>)` and the cast failed at start-up. **alert-evaluator could not start at all**; unit tests do not build the Spring context, so only the IT could see it. | Typed local variable `DirectExchange dlx = ...build();` then `new Declarables(dlx)`. |
| 3 | `docker-compose.acceptance.yml` | Testcontainers parses the compose files itself (SnakeYAML) and does not know Compose's `!override` / `!reset` tags. | No tags. `docker-compose.yml` publishes `"${GATEWAY_PORTS:-8080:8080}"` (same for RabbitMQ UI and Mailpit UI); the tests set `GATEWAY_PORTS=8080` = random host port. Normal `docker compose up` is unchanged. |
| 4 | `SystemUnderTest` | A port-based wait strategy for WireMock: Testcontainers only knows ports of services registered with `withExposedService`. | Wait with Awaitility until WireMock's admin API answers. |
| 5 | `SystemUnderTest` | `getMappedPort()` fails for the same reason. | Read the host port from the container's details (`docker inspect`): `hostPort(container, port)`. |

Problems 3 to 5 were in the test set-up; once they were fixed, all 6 scenarios passed on the first full run.

## 6. Known weak spots

- **A small race between scenarios.** A poll cycle that started before the previous scenario's cleanup can
  still publish a reading afterwards. The next scenario uses a new user, a new rule and a new webhook path,
  so the old reading only matters if it reaches the evaluator AFTER the new rule does. The publish happens
  milliseconds after the fetch, while the new rule needs several HTTP calls and a message first, so this is
  very unlikely, but not impossible (it would show up as an unexpected alert in "No alert ...").
- **"The poller runs" counts requests, not cycles.** It is exact for successful polls of one city. With more
  tracked cities (for example rules left over after a failed cleanup) it waits for fewer cycles than it
  says; the following `atMost` / `during` checks still cover several cycles.
