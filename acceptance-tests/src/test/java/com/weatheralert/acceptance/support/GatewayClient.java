package com.weatheralert.acceptance.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.Map;

/**
 * Calls the system's public REST API through the gateway, like a real client (curl, a mobile app).
 *
 * <p>The scenarios check status codes such as 400 themselves, so this client must NOT throw on 4xx/5xx
 * (RestClient's default). {@code exchange(...)} hands us the raw response whatever its status.
 *
 * <p>Bodies are read as {@link JsonNode} (a JSON tree), not as Java records: the acceptance tests should
 * depend on the API's JSON, not on the services' Java classes.
 */
public class GatewayClient {

    /** One HTTP answer: status code plus the JSON body (MissingNode if there was none). */
    public record Response(int status, JsonNode body) {
    }

    private static final ObjectMapper JSON = new ObjectMapper();

    private final RestClient http;

    public GatewayClient(URI gatewayUrl) {
        this.http = RestClient.builder().baseUrl(gatewayUrl.toString()).build();
    }

    public Response post(String path, Map<String, Object> body) {
        return http.post().uri(path)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .exchange((request, response) -> new Response(response.getStatusCode().value(), read(response.getBody())));
    }

    public Response get(String path, Object... uriVariables) {
        return http.get().uri(path, uriVariables)
                .exchange((request, response) -> new Response(response.getStatusCode().value(), read(response.getBody())));
    }

    public Response delete(String path, Object... uriVariables) {
        return http.delete().uri(path, uriVariables)
                .exchange((request, response) -> new Response(response.getStatusCode().value(), read(response.getBody())));
    }

    private static JsonNode read(InputStream body) throws IOException {
        byte[] bytes = body.readAllBytes();
        return bytes.length == 0 ? MissingNode.getInstance() : JSON.readTree(bytes);
    }
}
