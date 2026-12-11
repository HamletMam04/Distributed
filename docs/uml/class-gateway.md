# Class Diagram — `gateway`

Dependency: `spring-cloud-starter-gateway-server-webmvc` (servlet-based Spring Cloud Gateway).
No database, no RabbitMQ.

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
        +rulesRoute(ServiceUrlsProperties) RouterFunction~ServerResponse~
        +readingsRoute(ServiceUrlsProperties) RouterFunction~ServerResponse~
        +alertsRoute(ServiceUrlsProperties) RouterFunction~ServerResponse~
        +notificationsRoute(ServiceUrlsProperties) RouterFunction~ServerResponse~
        -proxy(String id, String path, URI target) RouterFunction~ServerResponse~
    }

    class CorrelationIdFilterFunctions {
        <<final>>
        +String HEADER$
        +ensureCorrelationId()$ Function~ServerRequest, ServerRequest~
        +echoCorrelationId()$ BiFunction~ServerRequest, ServerResponse, ServerResponse~
    }

    GatewayApplication ..> GatewayRoutesConfig : component scan
    GatewayRoutesConfig --> ServiceUrlsProperties : target URIs
    GatewayRoutesConfig ..> CorrelationIdFilterFunctions : before / after filters
```

## Notes

- `proxy(...)` is the one private helper that builds every route:
  `route(id).route(path(path), http()).before(uri(target)).before(ensureCorrelationId()).after(echoCorrelationId()).build()`.
  The four public `@Bean` methods differ only in path and target, which makes the routing
  table easy to read.
- `ensureCorrelationId()` copies the incoming `X-Correlation-Id` header or generates a UUID.
  `echoCorrelationId()` returns the same header to the client so the client can quote it.
- `/internal/**` is **not** routed. This is deliberate (architecture §7.1).
