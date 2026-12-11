# Step 6 — gateway (code walkthrough)

**Goal of this step:** one entry point for the whole system. Clients talk only to
`http://localhost:8080`. The gateway forwards each `/api/**` path to the service that owns it,
starts the correlation id of every request, and keeps internal endpoints unreachable.
With this step the four temporary service ports (8081–8084) are gone from Docker Compose.

This is the **API Gateway** pattern (design-patterns.md §2.1), the last of the core patterns.

## 1. What was built

```
gateway/
  pom.xml                               Spring Cloud 2025.0.3 BOM (this module only) + gateway-server-webmvc
  GatewayApplication                    @SpringBootApplication, @ConfigurationPropertiesScan
  config/ServiceUrlsProperties          gateway.services.* → four target URIs
  config/GatewayRoutesConfig            the routing table: 4 routes built by one helper; 503 on unreachable service
  filter/CorrelationIdFilterFunctions   before: ensure X-Correlation-Id; after: echo it
  resources/application.yml             port 8080, service URLs, HTTP/1.1 client with timeouts
  test/GatewayRoutesTest                real gateway + 4 WireMock "services"
docker-compose.yml                      + gateway (8080); 8081–8084 no longer published
```

## 2. Follow one request through the gateway

`POST http://localhost:8080/api/rules` with a JSON body, no correlation header.

| # | Where | What happens |
|---|---|---|
| 1 | Spring MVC `DispatcherServlet` | Finds the route whose predicate matches: `path("/api/rules/**")` → route `rules`. (`/internal/cities` matches no route → 404.) |
| 2 | `before(uri(...))` | Target = `gateway.services.subscription-api` = `http://subscription-api:8081` in Compose. |
| 3 | `before(ensureCorrelationId())` | No (safe) incoming id → new UUID; header set on the forwarded request; id kept in a request attribute. |
| 4 | `http()` handler | Sends `POST http://subscription-api:8081/api/rules` (same path, query and body) over HTTP/1.1. |
| 5 | subscription-api | Its `CorrelationIdFilter` adopts the id; the rule is created; the `RuleChangedEvent` carries the same id to RabbitMQ. |
| 6 | `http()` handler | Copies status `201`, headers (relative `Location: /api/rules/{id}`) and body back. |
| 7 | `after(echoCorrelationId())` | Adds `X-Correlation-Id` to the answer, so the client can quote it. |

If subscription-api is down at step 4: `ResourceAccessException` → `onError` → `503` problem+json
with the `correlationId`.

## 3. Decisions taken in this step

| Decision | Why |
|---|---|
| **Spring Cloud BOM imported in the gateway module only** | Only the gateway uses Spring Cloud. In the root POM it could change library versions of the other services. |
| Starter `spring-cloud-starter-gateway-server-webmvc` | The name since Spring Cloud 2025.0 (Gateway 4.3). Servlet-based, like the services (ADR-01). |
| **Outgoing calls over plain HTTP/1.1** (`spring.http.client.factory: simple`) | Found by a failing test: the default JDK client tried an HTTP/2 upgrade and the POST came back as a cancelled stream (500). Inside our network HTTP/2 brings nothing; HTTP/1.1 is predictable with every server. |
| **503 problem+json when a service is unreachable** (added to the design) | A bare 500 says "the gateway is broken"; 503 says "try again later", which is the truth. No internal host names in the answer. |
| After-filter leaves an existing header alone | Found by a failing test: the gateway's own 503 response has read-only headers, so `set` threw. |
| Unsafe incoming correlation ids are **replaced** | Same rule as subscription-api (letters, digits, `-`, ≤ 64), so nothing odd reaches any log. |
| `/internal/**` protected by having **no route** | Nothing to configure, nothing to forget. Verified by a test. |
| Read timeout 10 s | Longer than any service needs for its own work; a hanging service still cannot block a gateway thread forever. |
| Compose: only 8080, 15672 (RabbitMQ UI), 8025 (Mailpit UI) published | The services are reachable only inside the Docker network, as designed (architecture §7.1). |
| Environment variables `GATEWAY_SERVICES_SUBSCRIPTIONAPI`, … | Spring drops dashes in env-var names (same rule as the poller in Step 4). |

## 4. Tests in this step

| Test | Kind | Proves |
|---|---|---|
| `GatewayRoutesTest` (8 tests) | `@SpringBootTest` on a random port + **4 WireMock servers** (real HTTP, no Docker) | POST with body forwarded, 201 + relative `Location` passed back; each path reaches its own service with its query string and nothing leaks to another; correlation id generated, forwarded and echoed; a client id is kept, an unsafe one replaced; service errors (404 problem+json) pass through; unreachable service → 503 problem+json with correlation id and no host name; `/internal/cities` → 404 and never forwarded; `/actuator/health` is the gateway's own |

Result: **8 new tests passed (170 in total). They run without Docker, so the gateway is fully verified
on this machine** — except inside Compose.

## 5. Not verified yet

- The whole system behind the gateway in `docker compose up` (no Docker on this machine).
- The 13 Testcontainers integration tests of the other services (same reason).
