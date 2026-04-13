# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

Spring Boot 4.0.3 GraphQL backend for a sports app that organizes and manages games with friends. Uses Java 25, Spring Modulith for modular architecture, and PostgreSQL for persistence.

## Build & Run Commands

```bash
# Run locally (starts Docker Compose services automatically)
./gradlew bootRun --args='--spring.profiles.active=local'

# Run tests
./gradlew test

# Run a single test class
./gradlew test --tests "com.wilton.playground.SomeTest"

# Run a single test method
./gradlew test --tests "com.wilton.playground.SomeTest.testMethod"

# Format code (Palantir Java Format)
./gradlew spotlessApply

# Build JAR
./gradlew bootJar
```

## Architecture

**Spring Modulith** with feature-based modules:

- **core**: Game management, players, team instances, livestreams
- **user**: User management, follows, authentication
- **notification**: Chat messaging, WebSocket subscriptions
- **statistic**: Sport-specific statistics (basketball, football, pickleball, tennis, etc.)
- **common**: Shared utilities, exceptions, security, base entities
- **configuration**: Spring config, security, GraphQL setup

Each module follows: `controller → service → repository → domain`

**Additional technologies:**
- **AWS S3**: Resource/file storage (presigned URLs)
- **Quartz**: Job scheduling (JDBC job store with PostgreSQL)
- **PostGIS + hibernate-spatial**: Geospatial data support
- **Virtual threads**: Enabled (`spring.threads.virtual.enabled=true`)
- **No `@RequestScope`**: It relies on `RequestContextHolder` ThreadLocal, which is not propagated to the different threads that Spring GraphQL data fetchers (`@SchemaMapping`, `@BatchMapping`) execute on — especially with virtual threads enabled. Use explicit parameter passing or `computeIfAbsent` caching instead.
- **Spring Events**: Event-driven communication between modules (listeners in `core` and `statistic` modules)

## Skills

- **Adding a new sport type**: Use the `add-sport-type` skill (`.claude/skills/add-sport-type/`) for a step-by-step guide covering all ~20 files that need updating (enums, GraphQL schema, entities, sealed interfaces, repositories, services, converters, controllers, DTOs, migrations, statistics, Cerbos policies, tests).

## Key Patterns

- **GraphQL-first**: Schemas in `src/main/resources/graphql/*.graphqls`
- **Converter pattern**: Controllers use `*InputGraphQLDtoTo*Request` and `*To*GraphQLDto` converters
- **Base entity**: All JPA entities extend `AbstractAuditingEntity<ID>` for audit fields
- **Authorization**: Cerbos ABAC policies in `cerbos/policies/` directory
- **Authentication**: Keycloak OAuth2 with JWT Bearer tokens
- **Logging**: Use `org.slf4j.Logger` via `LoggerFactory.getLogger(ClassName.class)`
- **Constructor injection**: All Spring beans (`@Service`, `@Component`, `@Controller`, etc.) with constructor dependencies must have `@Autowired` annotated above the constructor
- **Imports**: Never import `*`. Never use inline fully-qualified class names — always add a proper import and use the simple name.
- **`Collectors.toMap` and nulls**: `Collectors.toMap` throws NPE on null values. Use `HashMap` with imperative loop when values may be null (e.g., batch mappings where auth filtering can remove entities).
- **Nullable fields**: Store nullable types as fields, return `Optional.ofNullable()` from getters.
- **Repository queries**: Prefer Spring Data JPA auto-generated queries from method names over `@Query` annotations. Only use `@Query` when the derived query cannot express the logic (e.g., native SQL, complex joins, aggregations).

## GraphQL

- Endpoint: `POST /graphql`
- GraphiQL UI: `GET /graphiql` (local/dev only)
- WebSocket: `ws://localhost:8080/graphql` (subscriptions)
- Custom scalars: `DateTime`, `JSON`, `Long` - new scalars should follow https://github.com/graphql-java/graphql-java-extended-scalars if they are present there
- **IDs are unique per-type, not globally unique.** Types implement the `Node` interface for the `id: ID!` contract, but IDs come from separate database tables. Do not implement a generic `node(id: ID!)` query. When an operation needs to identify an entity that could be one of multiple types (e.g., removing a game participant), use `@oneOf` input to explicitly specify the type.
- **ID types:** All entity IDs are BIGINT PostgreSQL primary keys (sequence-generated). `PlaygroundUser` has a separate `keycloak_sub` column (unique, not the PK) used only by the JWT authentication converter for login/provisioning. The Keycloak `sub` never leaks past the security layer — all internal code uses the Long PK.
- **GraphQL ID scalar:** All entity IDs use `ID!` in the GraphQL schema. It's up to the implementation to decide the backing type — Spring GraphQL auto-coerces between `String` and `Long`. Never change `ID!` to `Long!` for entity identifiers.
- **Pagination**: Cursor-based window pagination (Relay connections) for infinite scroll. Do not add `totalCount` to Connection types — it adds unnecessary `COUNT(*)` overhead and the frontend does not need it.
  - **Top-down (feed, notifications)**: Newest at top, scroll down for older → sort **DESC** + client uses `first`/`after`
  - **Bottom-up (chat)**: Oldest at top, newest at bottom, scroll up for older → sort **ASC** + client uses `last`/`before`
- **Design**: Currently nothing is consuming this API so its design can change dynamically. Do not worry about breaking changes. Always aim for the most correct graphql design.

## External Services (Docker Compose)

- **PostGIS 18-3.6** (PostgreSQL 18 + PostGIS): Database on port 5432, with hibernate-spatial for geospatial queries
- **Keycloak 26.5.0**: OAuth2/OIDC on port 8081 (local profile)
- **Cerbos 0.50.0**: Authorization engine on port 3593

Profiles:
- `local`: All services in Docker Compose including Keycloak
- `dev`: External Keycloak, local Postgres + Cerbos
- `prod`: Production configuration

## Database

PostgreSQL with Spring Data JPA. Migrations in `src/main/resources/db/migration/`. Connection defaults: `localhost:5432/playground`, user `myuser`, password `secret`.
Always prioritize correct database design. Breaking changes are encouraged if it makes it more correct. Nothing is using this DB right now so always add changes to the V1 flyway

## Testing

**Four test layers:**
- **Unit tests**: JUnit 5 + Mockito. Use `MockitoAnnotations.openMocks(this)` + manual constructor injection (not `@ExtendWith(MockitoExtension.class)` or `@InjectMocks`). Group with `@Nested` classes. AssertJ assertions.
- **GraphQL controller tests**: `@GraphQlTest` extending `AbstractGraphQlTest` (`src/test/java/.../common/graphql/`). Uses `WebGraphQlTester`, `setAuthentication()`, `stubNoBlockedUsers()`.
- **Integration tests**: `@SpringBootTest` extending `AbstractIntegrationTest` (`src/test/java/.../integration/`). Testcontainers with PostGIS + Cerbos (real policies from `cerbos/policies/`). JWT mocked via `authenticatedTester(keycloakSub, username)` — the first arg is a unique Keycloak sub string (not the Long PK). Use `getCurrentUserId(tester)` after provisioning to get the database-assigned Long ID. Tables truncated after each test. All data created via GraphQL mutations.
- **Repository tests**: `@DataJpaTest` extending `AbstractDataJpaTest` (`src/test/java/.../common/repository/`).
