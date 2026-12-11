# Class Diagram — `gateway`

Matches the code of Step 6 (`gateway/src/main/java/com/weatheralert/gateway`).

Dependency: `spring-cloud-starter-gateway-server-webmvc` (servlet-based Spring Cloud Gateway,
Spring Cloud 2025.0.3, imported as a BOM in the gateway module only). Also `common` for the header
name constants. No database, no RabbitMQ.

| Package | Classes |
|---|---|
| `com.weatheralert.gateway` | `GatewayApplication` |
| `com.weatheralert.gateway.config` | `GatewayRoutesConfig`, `ServiceUrlsProperties` |
| `com.weatheralert.gateway.filter` | `CorrelationIdFilterFunctions` |

```mermaid
classDiagram
    direction LR

    class GatewayApplication {
        <<SpringBootApplication>>
        +main(String[] args)$ void
    }

    class ServiceUrlsProperties {
        <<record, ConfigurationProperties gateway.services>>
        +URI subscriptionApi
        +URI weatherPoller
        +URI alertEvaluator
        +URI notifier
    }

    class GatewayRoutesConfig {
        <<Configuration>>
        +rulesRoute(ServiceUrlsProperties) RouterFunction
        +readingsRoute(ServiceUrlsProperties) RouterFunction
        +alertsRoute(ServiceUrlsProperties) RouterFunction
        +notificationsRoute(ServiceUrlsProperties) RouterFunction
        -proxy(String id, String pathPattern, URI target)$ RouterFunction
        -serviceUnavailable(String routeId, ServerRequest)$ ServerResponse
    }

    class CorrelationIdFilterFunctions {
        <<final>>
        +String ATTRIBUTE$
        +ensureCorrelationId()$ Function
        +echoCorrelationId()$ BiFunction
    }

    GatewayApplication ..> GatewayRoutesConfig : component scan
    GatewayRoutesConfig --> ServiceUrlsProperties : target URIs
    GatewayRoutesConfig ..> CorrelationIdFilterFunctions : before / after filters
```

## Notes

- `proxy(...)` is the one private helper that builds every route:
  `route(id).route(path(pattern), http()).before(uri(target)).before(ensureCorrelationId()).after(echoCorrelationId()).onError(ResourceAccessException.class, …).build()`.
  The four public `@Bean` methods differ only in path and target, so the routing table reads like
  the table in architecture §7.1.
- `ensureCorrelationId()` keeps a safe incoming `X-Correlation-Id` (letters, digits, `-`, max 64)
  or generates a UUID. It sets the header on the forwarded request and stores the id in a request
  attribute. `echoCorrelationId()` reads that attribute and adds the header to the answer, unless the
  answer already has it (the gateway's own 503 answer, whose headers are read-only).
- `onError(ResourceAccessException)`: service not reachable → 503 problem+json with `correlationId`.
- `/internal/**` is **not routed**: it has no route, so Spring MVC answers 404. Nothing to forget.
- Outgoing calls use plain HTTP/1.1 (`spring.http.client.factory: simple`, connect 2 s, read 10 s).
