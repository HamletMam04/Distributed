package com.weatheralert.acceptance.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.ok;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;

/**
 * The receiving end of WEBHOOK notifications, also played by the WireMock container.
 *
 * <p>Each user gets their own path, {@code /hooks/<userId>}. Because user ids are unique per scenario
 * ({@link ScenarioContext}), a scenario only ever sees the webhooks meant for it.
 *
 * <p>The notifier posts {@code {"subject": ..., "body": ..., "alert": {...AlertTriggeredMessage...}}}
 * (see notifier's WebhookNotificationChannel).
 */
public class WebhookInbox {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final WireMock wireMock;

    public WebhookInbox(WireMock wireMock) {
        this.wireMock = wireMock;
    }

    /** Answer 200 OK to every webhook call, so the notifier records the notification as SENT. */
    public void acceptAll() {
        wireMock.register(post(urlPathMatching("/hooks/.*")).willReturn(ok()));
    }

    /** The URL to put in a rule. Uses the Docker-internal host name, because the NOTIFIER calls it. */
    public String urlFor(String userId) {
        return SystemUnderTest.wireMockInternalUrl() + path(userId);
    }

    /** The "alert" part of every webhook body received for this user, oldest first. */
    public List<JsonNode> alertsFor(String userId) {
        List<LoggedRequest> requests = wireMock.find(postRequestedFor(urlPathEqualTo(path(userId))));
        return requests.stream().map(WebhookInbox::alertOf).toList();
    }

    private static String path(String userId) {
        return "/hooks/" + userId;
    }

    private static JsonNode alertOf(LoggedRequest request) {
        try {
            return JSON.readTree(request.getBodyAsString()).path("alert");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
