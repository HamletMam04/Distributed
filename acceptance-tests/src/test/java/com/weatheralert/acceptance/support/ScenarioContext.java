package com.weatheralert.acceptance.support;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * State of ONE scenario, shared by all step classes.
 *
 * <p>Cucumber's PicoContainer creates a fresh instance at the start of every scenario and passes the same
 * instance to every step class whose constructor asks for it. When the scenario ends, it is thrown away.
 *
 * <p><b>Why unique user ids?</b> All scenarios run against the same, long-running system, whose databases
 * keep what earlier scenarios created. A feature file says "alice"; this class turns that into e.g.
 * "alice-3f9c2a1b", different in every scenario. So "alice has 1 rule" cannot count a rule left over from
 * another scenario.
 */
public class ScenarioContext {

    private final String suffix = UUID.randomUUID().toString().substring(0, 8);
    private final List<String> createdRuleIds = new ArrayList<>();
    private GatewayClient.Response lastResponse;
    private String webhookUser;

    /** "alice" → "alice-3f9c2a1b" (the same result for the whole scenario). */
    public String userId(String name) {
        return name + "-" + suffix;
    }

    public void ruleCreated(String ruleId) {
        createdRuleIds.add(ruleId);
    }

    /** Rules to delete after the scenario. */
    public List<String> createdRuleIds() {
        return List.copyOf(createdRuleIds);
    }

    public GatewayClient.Response lastResponse() {
        if (lastResponse == null) {
            throw new IllegalStateException("No request was sent yet in this scenario");
        }
        return lastResponse;
    }

    public void lastResponse(GatewayClient.Response response) {
        this.lastResponse = response;
    }

    /** The (unique) user whose webhook the "the webhook receives ..." steps look at. */
    public String webhookUser() {
        if (webhookUser == null) {
            throw new IllegalStateException("No WEBHOOK rule was created yet in this scenario");
        }
        return webhookUser;
    }

    public void webhookUser(String userId) {
        this.webhookUser = userId;
    }
}
