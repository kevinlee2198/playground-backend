---
name: docker-patterns
description: Docker and Docker Compose patterns for this Spring Boot 4 project. Covers the local dev stack (PostGIS, Keycloak, Cerbos), Spring Boot Docker Compose integration, multi-stage Java 25 Dockerfiles, networking, and container debugging.
---

# Docker Patterns

Docker Compose patterns for this project's local development stack.

## Project Stack

This project uses `spring-boot-docker-compose` to auto-start containers on `bootRun`. Compose files:

- `compose-local.yaml` — Full stack: PostGIS 18, Keycloak 26.5, Cerbos 0.50
- `compose-dev.yaml` — No Keycloak (uses external instance)

Services:

| Service | Image | Host Port |
|---------|-------|-----------|
| App Postgres | `postgis/postgis:18-3.6` | 5432 |
| Keycloak Postgres | `postgres:18.1` | 5433 |
| Keycloak | `keycloak:26.5.0` | 8081 |
| Cerbos | `cerbos:0.50.0` | 3592, 3593 |

## Compose Patterns

### Health Checks

```yaml
postgres:
  healthcheck:
    test: ["CMD-SHELL", "pg_isready -U myuser -d playground"]
    interval: 10s
    timeout: 5s
    retries: 5
    start_period: 5s
```

### Service Dependencies

```yaml
keycloak:
  depends_on:
    keycloak-postgres:
      condition: service_healthy
```

### Ignoring Containers from Spring Boot Auto-Config

```yaml
keycloak-postgres:
  labels:
    org.springframework.boot.ignore: true
```

### Volume Mounting for Cerbos Policies

```yaml
cerbos:
  volumes:
    - ./cerbos/policies:/policies
```

## Multi-Stage Spring Boot Dockerfile

```dockerfile
# Stage 1: Build
FROM eclipse-temurin:25-jdk-alpine AS build
WORKDIR /app
COPY gradle/ gradle/
COPY gradlew build.gradle.kts settings.gradle.kts ./
RUN ./gradlew dependencies --no-daemon
COPY src/ src/
RUN ./gradlew bootJar --no-daemon -x test

# Stage 2: Runtime
FROM eclipse-temurin:25-jre-alpine AS runtime
WORKDIR /app
RUN addgroup -g 1001 -S app && adduser -S app -u 1001
USER app
COPY --from=build --chown=app:app /app/build/libs/*.jar app.jar
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=3s CMD wget -qO- http://localhost:8080/actuator/health || exit 1
ENTRYPOINT ["java", "-jar", "app.jar"]
```

## .dockerignore

```
.gradle
build
.git
.env
*.log
.idea
*.iml
```

## Debugging

```bash
# View logs
docker compose -f compose-local.yaml logs -f postgres
docker compose -f compose-local.yaml logs --tail=50 keycloak

# Shell into container
docker compose -f compose-local.yaml exec postgres psql -U myuser -d playground

# Recreate (no service is built here; all images are pulled)
docker compose -f compose-local.yaml up --force-recreate

# Clean up
docker compose -f compose-local.yaml down
docker compose -f compose-local.yaml down -v   # removes volumes (DESTRUCTIVE)
```

## Container Security

- Pin image tags (never `:latest`)
- Run as non-root user
- Use `security_opt: [no-new-privileges:true]`
- No secrets in image layers — use env vars or Docker secrets
