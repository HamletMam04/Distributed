# syntax=docker/dockerfile:1
#
# ONE Dockerfile for every Spring Boot service (architecture.md §10, ADR "one parametrised Dockerfile").
# docker-compose.yml passes the module to build:   build: { args: { MODULE: subscription-api } }
#
# Two stages:
#   1. "build": a full JDK + Maven image compiles the module and the modules it depends on (common).
#   2. runtime: only a JRE plus the single executable jar. Smaller image, and no compiler or source code shipped.

# ---------- Stage 1: build ----------
FROM maven:3.9-eclipse-temurin-21 AS build
ARG MODULE
WORKDIR /workspace

# The whole repository (minus what .dockerignore excludes). Maven needs the root pom and `common`.
COPY . .

# -pl ${MODULE}  : build only this module ("project list")...
# -am            : ..."also make" the modules it depends on (common)
# -DskipTests    : tests run in CI / `mvn verify`, not in every image build
# --mount=type=cache: keeps ~/.m2 between builds, so dependencies are downloaded once, not every time
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -q -pl ${MODULE} -am package -DskipTests

# ---------- Stage 2: runtime ----------
FROM eclipse-temurin:21-jre
ARG MODULE

# curl is used by the Compose health check (GET /actuator/health)
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/*

# Never run the application as root inside the container
RUN groupadd --system app && useradd --system --gid app app
USER app
WORKDIR /app

# The root pom sets <finalName>${artifactId}</finalName>, so the jar name is predictable
COPY --from=build /workspace/${MODULE}/target/${MODULE}.jar app.jar

# MaxRAMPercentage: let the JVM size its heap from the container's memory limit
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
