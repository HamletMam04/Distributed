package com.weatheralert.acceptance.steps;

import com.github.tomakehurst.wiremock.client.WireMock;
import com.weatheralert.acceptance.support.FakeOpenMeteo;
import com.weatheralert.acceptance.support.GatewayClient;
import com.weatheralert.acceptance.support.ScenarioContext;
import com.weatheralert.acceptance.support.SystemUnderTest;
import com.weatheralert.acceptance.support.WebhookInbox;
import io.cucumber.java.After;
import io.cucumber.java.AfterAll;
import io.cucumber.java.Before;
import io.cucumber.java.BeforeAll;

/**
 * Code that runs around the scenarios, not as a step. Cucumber's hook order:
 *
 * <pre>
 * BeforeAll (once) → [ Before → steps → After ] for every scenario → AfterAll (once)
 * </pre>
 */
public class Hooks {

    /** Berlin's real coordinates (as Open-Meteo's geocoding returns them). */
    static final double BERLIN_LATITUDE = 52.52437;
    static final double BERLIN_LONGITUDE = 13.41053;

    private final ScenarioContext context;

    public Hooks(ScenarioContext context) {
        this.context = context;
    }

    @BeforeAll
    public static void startSystem() {
        SystemUnderTest.start();
    }

    @AfterAll
    public static void stopSystem() {
        SystemUnderTest.stop();
    }

    /**
     * Every scenario starts from the same, known outside world:
     * no recorded requests, Berlin can be geocoded, a mild 10 °C, and webhooks answer 200.
     * A scenario's Given steps then change only what it is about (for example 32.4 °C).
     */
    @Before
    public void resetOutsideWorld() {
        WireMock wireMock = SystemUnderTest.wireMock();
        wireMock.resetMappings();    // remove the previous scenario's stubs
        wireMock.resetRequests();    // and forget the requests it received

        FakeOpenMeteo openMeteo = new FakeOpenMeteo(wireMock);
        openMeteo.knowsCity("Berlin", BERLIN_LATITUDE, BERLIN_LONGITUDE);
        openMeteo.reportsTemperature(10.0);
        new WebhookInbox(wireMock).acceptAll();
    }

    /**
     * Delete the scenario's rules, so the poller stops polling for them and the evaluator stops evaluating
     * them. (The user ids are unique anyway, so leftovers could not break assertions, but they would make the
     * system busier with every scenario.) Errors are ignored: cleanup must not hide the real test result.
     */
    @After
    public void deleteCreatedRules() {
        GatewayClient gateway = new GatewayClient(SystemUnderTest.gatewayUrl());
        for (String ruleId : context.createdRuleIds()) {
            try {
                gateway.delete("/api/rules/{id}", ruleId);
            } catch (RuntimeException ignored) {
                // best effort
            }
        }
    }
}
