# Truffle Server

Backend for [Truffle](https://gettruffle.app). It collects public startup-support and youth-policy announcements every day, summarizes them, and tells each user whether they are likely eligible.

## Stack

Kotlin 2.3 · Spring Boot 4.1 · Java 25 · PostgreSQL 18 · Flyway · Gradle 9

## Run locally

Requirements: JDK 25 and Docker.

```bash
./gradlew bootRun
```

`bootRun` starts PostgreSQL and Mailpit from `deploy/compose.local.yaml`.

| What | Where |
| --- | --- |
| Health | http://localhost:8080/actuator/health |
| API docs | http://localhost:8080/swagger-ui/index.html |
| Local mail inbox | http://localhost:8025 |

To use a real SMTP server, copy `deploy/.env.example` to `deploy/.env` and fill it in.

## Check

```bash
./gradlew spotlessApply
./gradlew check
```

`check` runs formatting, the test suite (Docker is required for Testcontainers) and the architecture rules.
