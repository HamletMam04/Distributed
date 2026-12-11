package com.weatheralert.acceptance.steps;

import com.fasterxml.jackson.databind.JsonNode;
import com.weatheralert.acceptance.support.FakeOpenMeteo;
import com.weatheralert.acceptance.support.GatewayClient;
import com.weatheralert.acceptance.support.ScenarioContext;
import com.weatheralert.acceptance.support.SystemUnderTest;
import com.weatheralert.acceptance.support.WebhookInbox;
import com.weatheralert.common.message.CityKeys;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;

import java.time.Duration;
import java.util.List;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Steps about the asynchronous path (UC-05..UC-07):
 * Open-Meteo → poller → RabbitMQ → evaluator → RabbitMQ → notifier → webhook.
 *
 * <p><b>Why Awaitility everywhere?</b> Nothing here happens at the moment of the HTTP call. A reading is
 * fetched every 2 seconds, then travels through two queues. A test that checks once, immediately, would fail;
 * a test that sleeps a fixed 30 s would be slow. {@code await().atMost(30 s).until(...)} checks again and
 * again and continues AS SOON AS the condition is true.
 *
 * <p>"Nothing happens" is checked with {@code during(...)}: the condition must stay true for the whole time.
 */
public class AlertingSteps {

    /** "Nothing arrived" means: nothing arrived during this long (more than two poll cycles of 2 s). */
    private static final Duration QUIET_PERIOD = Duration.ofSeconds(6);

    private final ScenarioContext context;
    private final GatewayClient gateway = new GatewayClient(SystemUnderTest.gatewayUrl());
    private final FakeOpenMeteo openMeteo = new FakeOpenMeteo(SystemUnderTest.wireMock());
    private final WebhookInbox webhooks = new WebhookInbox(SystemUnderTest.wireMock());

    public AlertingSteps(ScenarioContext context) {
        this.context = context;
    }

    // ----- the outside world -----

    @Given("Open-Meteo reports {double} °C for {string}")
    public void openMeteoReports(double celsius, String city) {
        openMeteo.knowsCity(city, Hooks.BERLIN_LATITUDE, Hooks.BERLIN_LONGITUDE);
        openMeteo.reportsTemperature(celsius);
    }

    @Given("Open-Meteo answers every forecast request with HTTP {int}")
    public void openMeteoFails(int status) {
        openMeteo.failsWith(status);
    }

    // ----- the poller -----
    //
    // The poller runs on its own timer (every 2 s in the tests); a test cannot "press its button".
    // So "the poller runs N times" WAITS until WireMock has received N more forecast requests.
    // With one tracked city, a successful poll cycle sends exactly one forecast request.

    @When("the poller runs")
    public void pollerRunsOnce() {
        waitForForecastRequests(1);
    }

    @When("the poller runs twice")
    public void pollerRunsTwice() {
        waitForForecastRequests(2);
    }

    @When("the poller runs {int} times")
    public void pollerRunsTimes(int times) {
        waitForForecastRequests(times);
    }

    /**
     * For failure scenarios. A failing request is retried (up to 3 attempts per cycle), so here N requests
     * mean "the poller TRIED N times", not "N cycles".
     */
    @When("the poller tries to fetch the weather {int} times")
    public void pollerTries(int times) {
        waitForForecastRequests(times);
    }

    private void waitForForecastRequests(int count) {
        int before = openMeteo.forecastRequestCount();
        await("%d more forecast request(s)".formatted(count))
                .atMost(Duration.ofSeconds(30L + 5L * count))
                .pollInterval(Duration.ofMillis(500))
                .until(() -> openMeteo.forecastRequestCount() >= before + count);
    }

    // ----- what the user receives -----

    @Then("within {int} seconds the webhook receives an alert for {string} with value {double}")
    public void webhookReceivesAlert(int seconds, String city, double value) {
        String user = context.webhookUser();
        List<JsonNode> alerts = await("an alert at the webhook of " + user)
                .atMost(Duration.ofSeconds(seconds))
                .pollInterval(Duration.ofMillis(500))
                .until(() -> webhooks.alertsFor(user), list -> !list.isEmpty());

        JsonNode alert = alerts.getFirst();
        assertThat(alert.path("cityKey").asText()).isEqualTo(CityKeys.normalize(city));
        assertThat(alert.path("resolvedName").asText()).isEqualTo(city);
        assertThat(alert.path("actualValue").asDouble()).isEqualTo(value);
        assertThat(alert.path("userId").asText()).isEqualTo(user);
    }

    @Then("the webhook receives no alert")
    public void webhookReceivesNoAlert() {
        String user = context.webhookUser();
        await("no alert at the webhook of " + user)
                .during(QUIET_PERIOD)
                .atMost(QUIET_PERIOD.plusSeconds(2))
                .until(() -> webhooks.alertsFor(user).isEmpty());
    }

    /** First wait for the expected number, then check it STAYS there (no late duplicates). */
    @Then("the webhook receives exactly {int} alert(s)")
    public void webhookReceivesExactly(int expected) {
        String user = context.webhookUser();
        await("%d alert(s) at the webhook of %s".formatted(expected, user))
                .atMost(Duration.ofSeconds(30))
                .pollInterval(Duration.ofMillis(500))
                .until(() -> webhooks.alertsFor(user).size() >= expected);
        await("still exactly %d alert(s) at the webhook of %s".formatted(expected, user))
                .during(QUIET_PERIOD)
                .atMost(QUIET_PERIOD.plusSeconds(2))
                .until(() -> webhooks.alertsFor(user).size() == expected);
    }

    /** The notifier's own record of what it delivered (GET /api/notifications). */
    @Then("user {string} has {int} notification(s) with status {word}")
    public void userHasNotifications(String user, int expected, String status) {
        String userId = context.userId(user);
        await("%d %s notification(s) for %s".formatted(expected, status, userId))
                .atMost(Duration.ofSeconds(15))
                .pollInterval(Duration.ofMillis(500))
                .until(() -> countNotifications(userId, status) == expected);
    }

    private long countNotifications(String userId, String status) {
        GatewayClient.Response response = gateway.get("/api/notifications?userId={userId}", userId);
        assertThat(response.status()).isEqualTo(200);
        return StreamSupport.stream(response.body().spliterator(), false)
                .filter(notification -> status.equals(notification.path("status").asText()))
                .count();
    }
}
