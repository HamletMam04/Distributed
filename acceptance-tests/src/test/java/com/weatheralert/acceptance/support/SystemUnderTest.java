package com.weatheralert.acceptance.support;

import com.github.dockerjava.api.model.ExposedPort;
import com.github.dockerjava.api.model.Ports;
import com.github.tomakehurst.wiremock.client.WireMock;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.ComposeContainer;
import org.testcontainers.containers.ContainerState;
import org.testcontainers.containers.wait.strategy.Wait;

import java.io.File;
import java.net.URI;
import java.time.Duration;
import java.util.Map;

import static org.awaitility.Awaitility.await;

/**
 * The whole Weather Alert System, started ONCE for all scenarios with Docker Compose.
 *
 * <p>Starting it takes minutes (images are built from source, five Spring Boot services start one after the
 * other). Doing that per scenario would be far too slow, so the stack is shared. Scenarios stay independent
 * through unique user ids and cleanup, see {@link ScenarioContext} and {@code Hooks}.
 *
 * <p>Static fields, because Cucumber creates new step-definition objects for every scenario, but the
 * running stack must survive from the first scenario to the last.
 */
public final class SystemUnderTest {

    /** Paths are relative to the module directory, which is the working directory when Maven runs tests. */
    private static final File BASE_COMPOSE_FILE = new File("../docker-compose.yml");
    private static final File TEST_OVERRIDE_FILE = new File("docker-compose.acceptance.yml");

    private static final int GATEWAY_PORT = 8080;
    private static final int WIREMOCK_PORT = 8080;

    private static ComposeContainer compose;
    private static URI gatewayUrl;
    private static WireMock wireMock;

    private SystemUnderTest() {
    }

    public static synchronized void start() {
        if (compose != null) {
            return;
        }
        if (!DockerClientFactory.instance().isDockerAvailable()) {
            // Fail loudly: whoever runs -Pacceptance wants these tests, and "0 tests, all green" would lie.
            throw new IllegalStateException("The acceptance tests need a running Docker daemon.");
        }
        compose = new ComposeContainer(BASE_COMPOSE_FILE, TEST_OVERRIDE_FILE)
                // Use the `docker compose` command installed on this machine. It can build images from
                // the Dockerfile in the repository (the alternative, compose inside a container, cannot see it).
                .withLocalCompose(true)
                .withBuild(true)
                // docker-compose.yml publishes "${GATEWAY_PORTS:-8080:8080}" etc. Container port only = Docker picks
                // a free host port, so a running dev stack (8080, 15672, 8025) cannot clash with the tests.
                .withEnv(Map.of(
                        "GATEWAY_PORTS", String.valueOf(GATEWAY_PORT),
                        "RABBITMQ_UI_PORTS", "15672",
                        "MAILPIT_UI_PORTS", "8025"))
                // `docker compose up` already waits for every depends_on health check. The gateway is last in
                // the chain, so once IT is healthy, everything is. First build: several minutes.
                .waitingFor("gateway", Wait.forHealthcheck().withStartupTimeout(Duration.ofMinutes(15)))
                .withStartupTimeout(Duration.ofMinutes(15));
        compose.start();

        ContainerState gateway = service("gateway");
        gatewayUrl = URI.create("http://" + gateway.getHost() + ":" + hostPort(gateway, GATEWAY_PORT));

        ContainerState wiremock = service("wiremock");
        wireMock = new WireMock(wiremock.getHost(), hostPort(wiremock, WIREMOCK_PORT));
        // WireMock has no health check in Compose. Testcontainers' port-based waits only work for services
        // registered with withExposedService (which adds a helper "socat" container; we publish ports instead),
        // so wait here instead:
        // until its admin API answers.
        await("WireMock admin API").atMost(Duration.ofMinutes(1)).pollInterval(Duration.ofMillis(500))
                .ignoreExceptions()
                .until(() -> wireMock.allStubMappings() != null);
    }

    /** {@code docker compose down -v}: containers, network and the test databases' volumes are removed. */
    public static synchronized void stop() {
        if (compose != null) {
            compose.stop();
            compose = null;
        }
    }

    /** Where the tests send their HTTP requests: the gateway, exactly like a real client. */
    public static URI gatewayUrl() {
        return gatewayUrl;
    }

    /** Client for the WireMock container's admin API (create stubs, read received requests). */
    public static WireMock wireMock() {
        return wireMock;
    }

    /**
     * The address of WireMock as the SERVICES see it, inside the Docker network
     * (compose service name "wiremock"). Used as the webhook URL stored in a rule.
     */
    public static String wireMockInternalUrl() {
        return "http://wiremock:" + WIREMOCK_PORT;
    }

    /**
     * The random host port Docker chose for a container port, read from the container's details
     * ({@code docker inspect}). Testcontainers' own getMappedPort() does not work here: for Compose it only
     * knows the ports of services registered with withExposedService.
     */
    private static int hostPort(ContainerState container, int containerPort) {
        Ports.Binding[] bindings = container.getContainerInfo().getNetworkSettings().getPorts()
                .getBindings().get(ExposedPort.tcp(containerPort));
        if (bindings == null || bindings.length == 0) {
            throw new IllegalStateException("Port " + containerPort + " is not published by " + container.getContainerId());
        }
        return Integer.parseInt(bindings[0].getHostPortSpec());
    }

    private static ContainerState service(String name) {
        // Testcontainers adds the instance number itself: "gateway" means the container "gateway-1".
        return compose.getContainerByServiceName(name)
                .orElseThrow(() -> new IllegalStateException("Compose service not running: " + name));
    }
}
