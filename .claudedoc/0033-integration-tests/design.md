# Integration Test Design Spec

## Overview

Add end-to-end integration tests for the Spring Boot 4 GraphQL backend. These tests boot the full application context and execute GraphQL operations through the entire pipeline: HTTP → GraphQL engine → controller → converter → service → repository → database. The goal is to catch wiring bugs, transaction boundary issues, lazy-loading exceptions, and Cerbos policy misconfigurations that unit and slice tests miss.

## Test Infrastructure

### Framework

- `@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)` — boots the full Spring context with an embedded server
- `@AutoConfigureHttpGraphQlTester` (package: `org.springframework.boot.graphql.test.autoconfigure.tester`) — provides `HttpGraphQlTester` wired against the live server. Note: this package was relocated in Spring Boot 4.0 from the 3.x path `o.s.b.test.autoconfigure.graphql.tester`.
- Spring Boot 4.0.3, JUnit 5, AssertJ

### TestContainers

Two containers, started once per JVM via static initializers for context caching:

| Container | Image | Purpose |
|-----------|-------|---------|
| PostGIS | `postgis/postgis:18-3.6` | Real PostgreSQL + PostGIS. Flyway migrations run on startup. |
| Cerbos | `CerbosContainer` from `dev.cerbos:cerbos-sdk-java:0.18.0` (`dev.cerbos.sdk.CerbosContainer`) | Real ABAC policy engine. Policies mounted from `cerbos/policies/`. Default image: `ghcr.io/cerbos/cerbos:latest`. |

Both use `@ServiceConnection` (PostGIS) or `@DynamicPropertySource` (Cerbos) to inject connection details. `CerbosContainer` provides `getTarget()` which returns the gRPC address for `CerbosClientBuilder`.

### Authentication

Mock Keycloak, real everything else:

- `@MockitoBean JwtDecoder` (package: `org.springframework.test.context.bean.override.mockito`) — returns a `Jwt` object with configurable claims (`sub`, `preferred_username`, `email`, `realm_access.roles`). Note: `@MockBean` was removed in Spring Boot 4.0; `@MockitoBean` is the replacement.
- The real `PlaygroundPrincipalJwtAuthenticationConverter` processes the Jwt → creates `PlaygroundPrincipal` → auto-provisions user in DB
- Helper method: `authenticatedTester(userId, username)` returns an `HttpGraphQlTester` with `Authorization: Bearer test-token-{userId}` header
- This tests the full auth pipeline except JWT signature validation (Keycloak's responsibility)

### Test Isolation

`@Transactional` rollback does **not** work with `RANDOM_PORT` because the HTTP request executes on a separate thread/transaction. Instead:

- **Truncate all tables in `@AfterEach`** using Hibernate's `SchemaManager.truncateMappedObjects()` (available since Hibernate 6.2). This automatically truncates all JPA-mapped entities in FK-safe order.
- This keeps the single cached Spring context while ensuring test isolation
- Access via `entityManagerFactory.unwrap(SessionFactoryImplementor.class).getSchemaManager().truncateMappedObjects()`

### Base Class

```java
import org.springframework.boot.graphql.test.autoconfigure.tester.AutoConfigureHttpGraphQlTester;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import dev.cerbos.sdk.CerbosContainer;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@AutoConfigureHttpGraphQlTester
public abstract class AbstractIntegrationTest {

    // --- TestContainers (shared, started once per JVM) ---
    // Do NOT use @Testcontainers/@Container — they conflict with the singleton pattern.
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(
        DockerImageName.parse("postgis/postgis:18-3.6").asCompatibleSubstituteFor("postgres"));

    // CerbosContainer from dev.cerbos:cerbos-sdk-java:0.18.0.
    // Default image: ghcr.io/cerbos/cerbos:latest. Auto-exposes ports 3592 + 3593.
    static CerbosContainer cerbos = new CerbosContainer()
        .withClasspathResourceMapping("cerbos/policies", "/policies", BindMode.READ_ONLY);

    static {
        postgres.start();
        cerbos.start();
    }

    @DynamicPropertySource
    static void cerbosProperties(DynamicPropertyRegistry registry) {
        // getTarget() returns gRPC address (e.g., "localhost:32789")
        // Property matches CerbosConfiguration.java: @Value("${playground.cerbos.server.url}")
        registry.add("playground.cerbos.server.url", cerbos::getTarget);
    }

    // --- GraphQL tester ---
    @Autowired
    HttpGraphQlTester graphQlTester;

    // --- Auth: mock JwtDecoder (replaces removed @MockBean) ---
    @MockitoBean
    JwtDecoder jwtDecoder;

    @Autowired
    EntityManagerFactory entityManagerFactory;

    @BeforeEach
    void configureJwtDecoder() {
        // Configure mock to return Jwt objects based on token string
        // Parse "test-token-{userId}" to extract userId and build Jwt with claims
    }

    // --- Auth helper ---
    protected HttpGraphQlTester authenticatedTester(String userId, String username) {
        return graphQlTester.mutate()
            .headers(h -> h.setBearerAuth("test-token-" + userId))
            .build();
    }

    // --- Test data helpers ---
    protected void createTestUser(String id, String username) { ... }
    protected Long createTestGame(SportType sportType, String ownerId) { ... }
    protected Long createTestPlayer(String userId) { ... }

    // --- Cleanup: Hibernate SchemaManager handles FK ordering automatically ---
    @AfterEach
    void truncateTables() {
        entityManagerFactory
            .unwrap(SessionFactoryImplementor.class)
            .getSchemaManager()
            .truncateMappedObjects();
    }
}
```

## Test Coverage Plan

### Phase 1: Smoketest & Framework Foundation

**Goal:** Prove the framework works end-to-end.

1. **`PlaygroundApplicationTests.contextLoads()`**
   - Un-comment `@SpringBootTest` and `@Test`
   - Add TestContainers for PostGIS
   - Verify the full Spring context starts without errors

2. **`AbstractIntegrationTest` base class**
   - PostGIS + Cerbos containers
   - Mocked JwtDecoder + auth helpers
   - Table truncation cleanup
   - Context caching verification (all subclasses share one context)

3. **`PlayerIntegrationTest` — first real test**
   - `createPlayer` mutation → verify response → `player` query → verify data matches
   - Validates: GraphQL → converter → service → repository → DB → response serialization

4. **Converter-in-transaction validation**
   - Test a `@BatchMapping`/`@SchemaMapping` that lazy-loads associations (e.g., `Game.metadata`)
   - Catches `LazyInitializationException` if converters run outside a Hibernate session

### Phase 2: Core Module

Highest value — most complex domain, most relationships and state transitions.

| Area | Tests | What It Catches |
|------|-------|-----------------|
| Game CRUD | `createGame` (per sport type) → `game` query → `updateGame` → `deleteGame` | Converter wiring, sport-specific metadata creation, cascade deletes |
| Game lifecycle | `startGame` → `endGame` → `finalizeGameResults` → `unfinalizeGameResults`; invalid transitions | State machine bugs, `InvalidGameStatusTransitionError` resolution |
| Participants | `addGameParticipant` (team + individual), `removeGameParticipant`, `addPlayerToTeamInstance`, `removePlayerFromTeamInstance` | Relationship management, unique constraints, participant metadata |
| Game members | `addGameEditor`, `removeGameEditor`, `transferGameOwnership` | Cerbos policy enforcement (owner-only actions), role checks |
| Metadata union | Query `Game.metadata` for Basketball, Tennis, Football | `GameMetadata` union type resolution via `@BatchMapping` |
| Player CRUD | Full lifecycle + User↔Player bidirectional relationship | Bidirectional JPA mapping, orphan removal |
| Livestream | `startLivestream` → `endLivestream`; cascade on game delete | Cascade behavior, unique constraint (game_id, user_id) |
| Feed | `friendsActivityFeed` with friendship setup | Cross-module query, friendship-based filtering |

### Phase 3: User Module

| Area | Tests | What It Catches |
|------|-------|-----------------|
| Friendship lifecycle | `sendFriendRequest` → `accept`/`decline` → `unfriend`, `cancelFriendRequest` | State transitions, `SelfActionError`, `FriendshipAlreadyExistsError` |
| Blocking | `blockUser` → verify visibility restrictions → `unblockUser` | `BlockedUserContext` propagation, `UserBlockedYouError` |
| User queries | `me`, `user(id)`, `searchUsers` | Trigram similarity search, CurrentUser vs User resolution |
| Batch mappings | `User.player`, `Player.user`, `HasUser.user` | N+1 prevention, lazy-loading in batch context |

### Phase 4: Notification Module

| Area | Tests | What It Catches |
|------|-------|-----------------|
| Chat rooms | `createDirectMessage`, `createGroupChat`, member ops, role transitions | `DirectMessageNotAllowedError` (blocked), `InsufficientRoleError`, `OwnerCannotLeaveError` |
| Chat messages | `sendChatMessage` → `updateChatMessage` → `deleteChatMessage`, reply threading | Message type inheritance (SINGLE_TABLE), soft delete, `MessageNotEditableError` |
| Notifications | Game start → notification created → `notifications` query → `readNotifications` | Event-driven notification creation, `@Async` listener execution |

### Phase 5: Statistic Module

| Area | Tests | What It Catches |
|------|-------|-----------------|
| Basketball box scores | `saveBasketballBoxScore(s)` → `basketballBoxScores` query with filters/sorts | Derived field computation (FG%, 3P%, etc.), unique constraint (player_id, game_id) |
| Cross-module events | Save box score → `BasketballScoreChangeApplicationEvent` → `BoxScoreSavedEvent` | Event bridge between statistic and core modules, `GameEventBridgeListener` |

### Phase 6: Pagination & Edge Cases

| Area | Tests | What It Catches |
|------|-------|-----------------|
| Cursor pagination | `first/after` (top-down) and `last/before` (bottom-up) for GameConnection, FriendshipConnection, ChatMessageConnection | PageInfo correctness, cursor encoding/decoding, empty pages |
| Error union resolution | Each error type returns with correct `__typename` and fields | Union type resolver configuration, error DTO mapping |
| Cascade deletes | Delete game → verify participants, teams, livestreams, members removed | `orphanRemoval`, `cascade = REMOVE`, FK constraints |
| Unique violations | Duplicate player for user, duplicate friendship, duplicate team name | Constraint violation → domain error mapping |

## Test Conventions

### Naming & Organization

- **Package:** `com.wilton.playground.integration` (flat, not mirroring module structure)
- **Class naming:** `{Domain}IntegrationTest.java` (e.g., `GameIntegrationTest`, `FriendshipIntegrationTest`)
- **`@Nested` classes** to group scenarios: `@Nested class Lifecycle { }`, `@Nested class Participants { }`

### GraphQL Documents

- Inline multi-line text blocks in test methods (consistent with existing `@GraphQlTest` conventions)
- Extract to constants for complex queries reused across test methods within the same class

### Assertions

- **Response:** `HttpGraphQlTester` fluent API — `.path("createGame.game.id").hasValue()`, `.path("createGame.__typename").isEqualTo("Game")`
- **Error unions:** `.path("createGame.__typename").isEqualTo("GameNotFoundError")`
- **DB state:** `@Autowired` repositories + AssertJ for post-mutation verification

### Auth Patterns

- **Default:** Authenticated user via `authenticatedTester(userId, username)`
- **Unauthenticated:** Raw `graphQlTester` without Bearer token
- **Permission denied:** Authenticated non-owner/non-editor → verify Cerbos denies the operation

### Test Data

- Use `@Autowired` repositories and services to create data (not raw SQL)
- Helper methods on `AbstractIntegrationTest` for common entities
- Each test sets up only what it needs — no shared fixtures across tests

## Implementation Order

1. **Smoketest passing** — `PlaygroundApplicationTests.contextLoads()`
2. **`AbstractIntegrationTest` base class** — containers, auth, cleanup
3. **`PlayerIntegrationTest`** — validate framework end-to-end
4. **`GameIntegrationTest`** — CRUD, lifecycle, participants, metadata
5. **`FriendshipIntegrationTest`** — friendship lifecycle, blocking
6. **`ChatIntegrationTest`** — rooms, messages
7. **`BasketballBoxScoreIntegrationTest`** — stats, cross-module events
8. **Pagination & edge case tests** — spread across existing test classes
