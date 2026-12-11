package com.weatheralert.gateway;

import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.weatheralert.common.messaging.MessageHeaders;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.matching;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * The real gateway on a random port, in front of FOUR separate WireMock servers that play the four services.
 * Because each service is a different server, a request that arrives at the right server proves the route.
 * Real HTTP end to end, no Docker needed.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GatewayRoutesTest {

    @RegisterExtension
    static WireMockExtension subscriptionApi = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();
    @RegisterExtension
    static WireMockExtension weatherPoller = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();
    @RegisterExtension
    static WireMockExtension alertEvaluator = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();
    @RegisterExtension
    static WireMockExtension notifier = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @DynamicPropertySource
    static void serviceUrls(DynamicPropertyRegistry registry) {
        registry.add("gateway.services.subscription-api", subscriptionApi::baseUrl);
        registry.add("gateway.services.weather-poller", weatherPoller::baseUrl);
        registry.add("gateway.services.alert-evaluator", alertEvaluator::baseUrl);
        registry.add("gateway.services.notifier", notifier::baseUrl);
    }

    @LocalServerPort
    private int port;

    private RestClient client;

    @BeforeEach
    void setUp() {
        client = RestClient.builder()
                .baseUrl("http://localhost:" + port)
                .defaultStatusHandler(status -> true, (request, response) -> { })   // we assert statuses ourselves
                .build();
    }

    @Test
    void postRuleIsForwardedWithBodyAndTheAnswerComesBackUnchanged() {
        subscriptionApi.stubFor(post(urlEqualTo("/api/rules")).willReturn(aResponse()
                .withStatus(201)
                .withHeader("Location", "/api/rules/41b7")
                .withHeader("Content-Type", "application/json")
                .withBody("{\"id\":\"41b7\"}")));

        ResponseEntity<String> response = client.post().uri("/api/rules")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"userId\":\"alice\",\"city\":\"Berlin\"}")
                .retrieve().toEntity(String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getHeaders().getLocation()).hasToString("/api/rules/41b7");   // relative: stays valid behind the gateway
        assertThat(response.getBody()).isEqualTo("{\"id\":\"41b7\"}");
        subscriptionApi.verify(postRequestedFor(urlEqualTo("/api/rules"))
                .withRequestBody(equalToJson("{\"userId\":\"alice\",\"city\":\"Berlin\"}")));
    }

    @Test
    void eachPathReachesItsOwnService() {
        subscriptionApi.stubFor(get(urlPathEqualTo("/api/rules/41b7")).willReturn(okJson("{}")));
        weatherPoller.stubFor(get(urlPathEqualTo("/api/readings/latest")).willReturn(okJson("{}")));
        alertEvaluator.stubFor(get(urlPathEqualTo("/api/alerts")).willReturn(okJson("[]")));
        notifier.stubFor(get(urlPathEqualTo("/api/notifications")).willReturn(okJson("[]")));

        assertThat(client.get().uri("/api/rules/41b7").retrieve().toBodilessEntity().getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(client.get().uri("/api/readings/latest?city=New York").retrieve().toBodilessEntity().getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(client.get().uri("/api/alerts?userId=alice").retrieve().toBodilessEntity().getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(client.get().uri("/api/notifications?userId=alice").retrieve().toBodilessEntity().getStatusCode()).isEqualTo(HttpStatus.OK);

        weatherPoller.verify(getRequestedFor(urlPathEqualTo("/api/readings/latest")).withQueryParam("city", equalTo("New York")));
        alertEvaluator.verify(getRequestedFor(urlPathEqualTo("/api/alerts")).withQueryParam("userId", equalTo("alice")));
        notifier.verify(getRequestedFor(urlPathEqualTo("/api/notifications")).withQueryParam("userId", equalTo("alice")));
        subscriptionApi.verify(1, anyRequestedFor(anyUrl()));   // nothing leaked to the wrong service
    }

    @Test
    void correlationIdIsCreatedForwardedAndEchoed() {
        alertEvaluator.stubFor(get(urlPathEqualTo("/api/alerts")).willReturn(okJson("[]")));

        ResponseEntity<Void> response = client.get().uri("/api/alerts?userId=alice").retrieve().toBodilessEntity();

        String echoed = response.getHeaders().getFirst(MessageHeaders.HTTP_CORRELATION_ID);
        assertThat(echoed).matches("[0-9a-f-]{36}");   // a generated UUID
        alertEvaluator.verify(getRequestedFor(urlPathEqualTo("/api/alerts"))
                .withHeader(MessageHeaders.HTTP_CORRELATION_ID, equalTo(echoed)));
    }

    @Test
    void clientCorrelationIdIsKeptButAnUnsafeOneIsReplaced() {
        notifier.stubFor(get(urlPathEqualTo("/api/notifications")).willReturn(okJson("[]")));

        ResponseEntity<Void> kept = client.get().uri("/api/notifications?userId=alice")
                .header(MessageHeaders.HTTP_CORRELATION_ID, "demo-42").retrieve().toBodilessEntity();
        ResponseEntity<Void> replaced = client.get().uri("/api/notifications?userId=alice")
                .header(MessageHeaders.HTTP_CORRELATION_ID, "bad id; drop table").retrieve().toBodilessEntity();

        assertThat(kept.getHeaders().getFirst(MessageHeaders.HTTP_CORRELATION_ID)).isEqualTo("demo-42");
        assertThat(replaced.getHeaders().getFirst(MessageHeaders.HTTP_CORRELATION_ID)).matches("[0-9a-f-]{36}");
        notifier.verify(0, getRequestedFor(urlPathEqualTo("/api/notifications"))
                .withHeader(MessageHeaders.HTTP_CORRELATION_ID, matching(".*drop.*")));
    }

    @Test
    void errorAnswersOfAServicePassThrough() {
        subscriptionApi.stubFor(get(urlPathEqualTo("/api/rules/unknown")).willReturn(aResponse()
                .withStatus(404).withHeader("Content-Type", "application/problem+json").withBody("{\"status\":404}")));

        ResponseEntity<String> response = client.get().uri("/api/rules/unknown").retrieve().toEntity(String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getHeaders().getContentType()).hasToString("application/problem+json");
    }

    @Test
    void unreachableServiceIsA503ProblemNotA500() {
        // The connection is dropped without an answer, like a container that is restarting.
        weatherPoller.stubFor(get(urlPathEqualTo("/api/readings/latest"))
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        ResponseEntity<String> response = client.get().uri("/api/readings/latest?city=Berlin")
                .header(MessageHeaders.HTTP_CORRELATION_ID, "demo-503").retrieve().toEntity(String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getHeaders().getContentType()).hasToString("application/problem+json");
        assertThat(response.getHeaders().getFirst(MessageHeaders.HTTP_CORRELATION_ID)).isEqualTo("demo-503");
        assertThat(response.getBody()).contains("\"correlationId\":\"demo-503\"").doesNotContain("localhost");
    }

    @Test
    void internalEndpointsAreNotReachableThroughTheGateway() {
        subscriptionApi.stubFor(get(urlEqualTo("/internal/cities")).willReturn(okJson("[\"berlin\"]")));

        ResponseEntity<String> response = client.get().uri("/internal/cities").retrieve().toEntity(String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        subscriptionApi.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void healthEndpointIsTheGatewaysOwn() {
        ResponseEntity<String> response = client.get().uri("/actuator/health").retrieve().toEntity(String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("UP");
    }
}
