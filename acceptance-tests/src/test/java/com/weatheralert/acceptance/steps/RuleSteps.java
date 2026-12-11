package com.weatheralert.acceptance.steps;

import com.fasterxml.jackson.databind.JsonNode;
import com.weatheralert.acceptance.support.GatewayClient;
import com.weatheralert.acceptance.support.ScenarioContext;
import com.weatheralert.acceptance.support.SystemUnderTest;
import com.weatheralert.acceptance.support.WebhookInbox;
import com.weatheralert.common.message.ChannelType;
import com.weatheralert.common.message.CityKeys;
import com.weatheralert.common.message.Condition;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;

import java.util.HashMap;
import java.util.Map;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Steps about alert rules (UC-01..UC-04). Everything goes through the gateway's /api/rules.
 */
public class RuleSteps {

    private final ScenarioContext context;
    private final GatewayClient gateway = new GatewayClient(SystemUnderTest.gatewayUrl());
    private final WebhookInbox webhooks = new WebhookInbox(SystemUnderTest.wireMock());

    public RuleSteps(ScenarioContext context) {
        this.context = context;
    }

    /** The channel target is chosen for the user: the test's webhook inbox, or an e-mail address. */
    @When("I create a rule for user {string} in {string} with {condition} {double} via {channel}")
    public void createRule(String user, String city, Condition condition, double threshold, ChannelType channel) {
        String userId = context.userId(user);
        String target = switch (channel) {
            case CONSOLE -> null;
            case WEBHOOK -> webhooks.urlFor(userId);
            case EMAIL -> userId + "@example.com";
        };
        createRule(userId, city, condition, threshold, channel, target);
    }

    /** The channel target is given by the scenario, for example an invalid one. */
    @When("I create a rule for user {string} in {string} with {condition} {double} via {channel} to {string}")
    public void createRuleWithTarget(String user, String city, Condition condition, double threshold,
                                     ChannelType channel, String target) {
        createRule(context.userId(user), city, condition, threshold, channel, target);
    }

    /** Same request as above, as a precondition: it must succeed. */
    @Given("user {string} has a rule for {string} with {condition} {double} via {channel}")
    public void existingRule(String user, String city, Condition condition, double threshold, ChannelType channel) {
        createRule(user, city, condition, threshold, channel);
        assertThat(context.lastResponse().status())
                .as("creating the rule (response: %s)", context.lastResponse().body())
                .isEqualTo(201);
    }

    @Then("the response status is {int}")
    public void responseStatusIs(int expected) {
        assertThat(context.lastResponse().status())
                .as("HTTP status (response: %s)", context.lastResponse().body())
                .isEqualTo(expected);
    }

    @Then("user {string} has {int} rule(s) for city {string}")
    public void userHasRules(String user, int expected, String city) {
        GatewayClient.Response response = gateway.get("/api/rules?userId={userId}", context.userId(user));
        assertThat(response.status()).isEqualTo(200);

        // Compare city KEYS, so "Berlin", "berlin" and " BERLIN " count as the same city (like the services do).
        String cityKey = CityKeys.normalize(city);
        long count = StreamSupport.stream(response.body().spliterator(), false)
                .map(rule -> rule.path("city").asText())
                .filter(ruleCity -> CityKeys.normalize(ruleCity).equals(cityKey))
                .count();
        assertThat(count).isEqualTo(expected);
    }

    private void createRule(String userId, String city, Condition condition, double threshold,
                            ChannelType channel, String target) {
        // HashMap, not Map.of: Map.of does not allow the null target of a CONSOLE rule.
        Map<String, Object> body = new HashMap<>();
        body.put("userId", userId);
        body.put("city", city);
        body.put("condition", condition.name());
        body.put("threshold", threshold);
        body.put("channel", channel.name());
        body.put("channelTarget", target);

        GatewayClient.Response response = gateway.post("/api/rules", body);
        context.lastResponse(response);
        if (response.status() == 201) {
            JsonNode id = response.body().path("id");
            context.ruleCreated(id.asText());
            if (channel == ChannelType.WEBHOOK) {
                context.webhookUser(userId);
            }
        }
    }
}
