# Integration Tests Implementation Plan

> **For agentic workers:** REQUIRED: Use superpowers:subagent-driven-development (if subagents available) or superpowers:executing-plans to implement this plan. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add end-to-end integration tests that boot the full Spring context and exercise GraphQL operations through the complete pipeline (HTTP → GraphQL → controller → converter → service → repository → DB), catching wiring bugs, transaction issues, and Cerbos policy misconfigurations.

**Architecture:** `@SpringBootTest(webEnvironment = RANDOM_PORT)` with `HttpGraphQlTester`, TestContainers (PostGIS + Cerbos), mocked `JwtDecoder` with real `PlaygroundPrincipalJwtAuthenticationConverter` for user auto-provisioning. Table truncation via Hibernate `SchemaManager` for test isolation.

**Tech Stack:** Spring Boot 4.0.3, Spring GraphQL, JUnit 5, TestContainers, Cerbos SDK 0.18.0, PostGIS 18-3.6, Mockito (`@MockitoBean`), AssertJ

**Spec:** `.claudedoc/0033-integration-tests/design.md`

---

## File Structure

```
src/test/
├── java/com/wilton/playground/
│   ├── PlaygroundApplicationTests.java              ← MODIFY: un-comment, add TestContainers
│   └── integration/
│       ├── AbstractIntegrationTest.java             ← CREATE: base class with containers, auth, cleanup
│       ├── PlayerIntegrationTest.java               ← CREATE: first integration test (Phase 1)
│       ├── GameIntegrationTest.java                 ← CREATE: game CRUD, lifecycle, metadata (Phase 2)
│       ├── GameParticipantIntegrationTest.java      ← CREATE: participants, roster management (Phase 2)
│       ├── GameMemberIntegrationTest.java           ← CREATE: editors, ownership transfer (Phase 2)
│       ├── FriendshipIntegrationTest.java           ← CREATE: friendship lifecycle, blocking (Phase 3)
│       ├── UserIntegrationTest.java                 ← CREATE: user queries, search (Phase 3)
│       ├── ChatRoomIntegrationTest.java             ← CREATE: DM, group chat, member ops (Phase 4)
│       ├── ChatMessageIntegrationTest.java          ← CREATE: send, update, delete messages (Phase 4)
│       ├── NotificationIntegrationTest.java         ← CREATE: event-driven notifications (Phase 4)
│       ├── LivestreamIntegrationTest.java           ← CREATE: livestream CRUD, cascade (Phase 2)
│       ├── FeedIntegrationTest.java                 ← CREATE: friends activity feed (Phase 2)
│       └── BasketballBoxScoreIntegrationTest.java   ← CREATE: box scores, cross-module events (Phase 5)
└── resources/
    └── (none needed — TestContainers + @MockitoBean handle all external deps)
```

---

## Chunk 1: Smoketest + Framework Foundation

### Task 1: Get PlaygroundApplicationTests.contextLoads() passing

**Files:**
- Modify: `src/test/java/com/wilton/playground/PlaygroundApplicationTests.java`

This is the canary test. If this passes, the full Spring context boots with TestContainers.

- [ ] **Step 1: Write the test**

Replace the commented-out test with a working `@SpringBootTest` that uses TestContainers for PostGIS and mocks external services (JwtDecoder, S3, Cerbos).

```java
package com.wilton.playground;

import dev.cerbos.sdk.CerbosBlockingClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.junit.jupiter.api.Test;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class PlaygroundApplicationTests {

    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(
            DockerImageName.parse("postgis/postgis:18-3.6").asCompatibleSubstituteFor("postgres"));

    static {
        postgres.start();
    }

    @DynamicPropertySource
    static void cerbosProperties(DynamicPropertyRegistry registry) {
        // Point Cerbos to a dummy URL; the bean is mocked anyway
        registry.add("playground.cerbos.server.url", () -> "localhost:3593");
    }

    @MockitoBean
    JwtDecoder jwtDecoder;

    @MockitoBean
    S3Client s3Client;

    @MockitoBean
    S3Presigner s3Presigner;

    @MockitoBean
    CerbosBlockingClient cerbosBlockingClient;

    @Test
    void contextLoads() {}
}
```

Key decisions:
- Mock `CerbosBlockingClient` directly (no Cerbos container yet — just proving context boots)
- Mock `S3Client` + `S3Presigner` because `S3Configuration` is `@ConditionalOnProperty` but the property exists in `application.yaml`
- Mock `JwtDecoder` since there's no `issuer-uri` in base config
- `playground.cerbos.server.url` is the actual property name (from `CerbosConfiguration.java:11`)

- [ ] **Step 2: Run the test**

Run: `./gradlew test --tests "com.wilton.playground.PlaygroundApplicationTests"`
Expected: PASS — context loads successfully with PostGIS container + mocked beans.

If it fails, debug the specific bean that can't initialize and add the appropriate mock.

- [ ] **Step 3: Commit**

```bash
git add src/test/java/com/wilton/playground/PlaygroundApplicationTests.java
git commit -m "feat: enable PlaygroundApplicationTests smoketest with TestContainers"
```

---

### Task 2: Create AbstractIntegrationTest base class

**Files:**
- Create: `src/test/java/com/wilton/playground/integration/AbstractIntegrationTest.java`

This is the foundation all integration tests extend. It provides: containers, auth, cleanup.

- [ ] **Step 1: Create the base class**

```java
package com.wilton.playground.integration;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.graphql.test.autoconfigure.tester.AutoConfigureHttpGraphQlTester;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import dev.cerbos.sdk.CerbosContainer;
import jakarta.persistence.EntityManagerFactory;
import org.testcontainers.containers.BindMode;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@AutoConfigureHttpGraphQlTester
public abstract class AbstractIntegrationTest {

    // --- TestContainers (shared, started once per JVM) ---
    // Do NOT use @Testcontainers/@Container — they conflict with singleton pattern.

    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(
            DockerImageName.parse("postgis/postgis:18-3.6").asCompatibleSubstituteFor("postgres"));

    // CerbosContainer is in dev.cerbos:cerbos-sdk-java:0.18.0 (already on classpath).
    // Default image: ghcr.io/cerbos/cerbos:latest. Exposes ports 3592 (HTTP) + 3593 (gRPC).
    // getTarget() returns the gRPC address for CerbosClientBuilder.
    static CerbosContainer cerbos = new CerbosContainer()
            .withClasspathResourceMapping("cerbos/policies", "/policies", BindMode.READ_ONLY);

    static {
        postgres.start();
        cerbos.start();
    }

    @DynamicPropertySource
    static void dynamicProperties(DynamicPropertyRegistry registry) {
        registry.add("playground.cerbos.server.url", cerbos::getTarget);
    }

    // --- GraphQL tester ---
    @Autowired
    protected HttpGraphQlTester graphQlTester;

    // --- Mocked external services ---
    @MockitoBean
    JwtDecoder jwtDecoder;

    @MockitoBean
    S3Client s3Client;

    @MockitoBean
    S3Presigner s3Presigner;

    // --- Cleanup ---
    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @BeforeEach
    void configureJwtDecoder() {
        when(jwtDecoder.decode(any())).thenAnswer(invocation -> {
            String token = invocation.getArgument(0);
            // Token format: "test-token-{userId}" where userId is the JWT sub claim
            String userId = token.startsWith("test-token-") ? token.substring("test-token-".length()) : token;
            return buildTestJwt(userId, "user-" + userId);
        });
    }

    @AfterEach
    void truncateTables() {
        entityManagerFactory
                .unwrap(SessionFactoryImplementor.class)
                .getSchemaManager()
                .truncateMappedObjects();
    }

    // --- Auth helpers ---

    /**
     * Returns an HttpGraphQlTester that sends requests as the given user.
     * The mocked JwtDecoder will decode "test-token-{userId}" into a Jwt with
     * the correct claims. The real PlaygroundPrincipalJwtAuthenticationConverter
     * processes it and auto-provisions the user in the DB on first use.
     */
    protected HttpGraphQlTester authenticatedTester(String userId) {
        return graphQlTester.mutate()
                .headers(h -> h.setBearerAuth("test-token-" + userId))
                .build();
    }

    /**
     * Returns an HttpGraphQlTester with a custom username in the JWT.
     * Useful for searchUsers tests where specific usernames matter.
     */
    protected HttpGraphQlTester authenticatedTester(String userId, String username) {
        // Override the default mock for this specific token
        when(jwtDecoder.decode("test-token-" + userId + "-" + username))
                .thenReturn(buildTestJwt(userId, username));
        return graphQlTester.mutate()
                .headers(h -> h.setBearerAuth("test-token-" + userId + "-" + username))
                .build();
    }

    /**
     * Builds a Jwt with the claims that PlaygroundPrincipalJwtAuthenticationConverter
     * and SecurityUtil expect: sub, preferred_username, email, given_name, family_name,
     * resource_access.
     */
    private Jwt buildTestJwt(String userId, String username) {
        return Jwt.withTokenValue("test-token-" + userId)
                .header("alg", "RS256")
                .claim("sub", userId)
                .claim("preferred_username", username)
                .claim("email", username + "@test.com")
                .claim("given_name", "Test")
                .claim("family_name", "User")
                .claim("resource_access", Map.of("playground", Map.of("roles", List.of("user"))))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(3600))
                .build();
    }
}
```

Key decisions:
- **`CerbosContainer` from `dev.cerbos:cerbos-sdk-java:0.18.0`** — Verified: the class exists at `dev.cerbos.sdk.CerbosContainer` in the SDK jar. It extends `GenericContainer`, uses image `ghcr.io/cerbos/cerbos` (default tag `latest`), auto-exposes ports 3592/3593, and provides `getTarget()` for `CerbosClientBuilder`. Policies are mounted via `withClasspathResourceMapping`. Note: `cerbos/policies/` is at the project root, not on the classpath — if `withClasspathResourceMapping` fails, switch to `withFileSystemBind("cerbos/policies", "/policies", BindMode.READ_ONLY)` which resolves relative to Gradle's working directory (project root).
- **S3 mocked** because integration tests don't test file upload flows (would need LocalStack)
- **`authenticatedTester(userId)`** — simple API. The converter auto-provisions the user, so no manual user creation needed for most tests.
- **`truncateMappedObjects()`** — if this doesn't work (Hibernate version issue), fallback to `TRUNCATE ... CASCADE` via `JdbcTemplate`.

- [ ] **Step 2: Run a basic test to verify the base class compiles**

The base class is abstract so it won't run on its own. Proceed to Task 3 to create the first concrete test.

- [ ] **Step 3: Commit**

```bash
git add src/test/java/com/wilton/playground/integration/AbstractIntegrationTest.java
git commit -m "feat: add AbstractIntegrationTest base class with TestContainers and auth"
```

---

### Task 3: Create PlayerIntegrationTest — first end-to-end test

**Files:**
- Create: `src/test/java/com/wilton/playground/integration/PlayerIntegrationTest.java`

**References:**
- Schema: `src/main/resources/graphql/player.graphqls` (Player type, CreatePlayerInput, etc.)
- Schema: `src/main/resources/graphql/schema.graphqls:121-127` (player queries), `schema.graphqls:213-223` (player mutations)
- Controller: `src/main/java/com/wilton/playground/core/controller/PlayerController.java`
- Converter: `src/main/java/com/wilton/playground/core/controller/converter/CreatePlayerInputGraphQLDtoToCreatePlayerRequest.java`
- Service: `src/main/java/com/wilton/playground/core/service/impl/PlayerServiceImpl.java`
- Domain: `src/main/java/com/wilton/playground/core/domain/Player.java`

- [ ] **Step 1: Write the createPlayer → player query test**

```java
package com.wilton.playground.integration;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class PlayerIntegrationTest extends AbstractIntegrationTest {

    private static final String USER_ID = "integ-test-user-1";

    @Nested
    class CreatePlayer {

        @Test
        void createPlayer_thenQueryById_returnsPlayer() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            // Create player
            String createPlayerId = tester.document("""
                    mutation {
                        createPlayer(input: { age: 25, height: 180.5, weight: 75.0 }) {
                            ... on CreatePlayerResponse {
                                player {
                                    id
                                    age
                                    height
                                    weight
                                    user {
                                        id
                                        username
                                    }
                                }
                            }
                            ... on PlayerAlreadyExistsError {
                                __typename
                            }
                        }
                    }
                    """)
                    .execute()
                    .path("createPlayer.player.age").entity(Integer.class).isEqualTo(25)
                    .path("createPlayer.player.height").entity(Float.class).isEqualTo(180.5f)
                    .path("createPlayer.player.weight").entity(Float.class).isEqualTo(75.0f)
                    .path("createPlayer.player.user.id").entity(String.class).isEqualTo(USER_ID)
                    .path("createPlayer.player.id").entity(String.class).get();

            // Query player back by ID
            tester.document("""
                    query($id: ID!) {
                        player(id: $id) {
                            id
                            age
                            height
                            weight
                            user {
                                id
                            }
                        }
                    }
                    """)
                    .variable("id", createPlayerId)
                    .execute()
                    .path("player.id").entity(String.class).isEqualTo(createPlayerId)
                    .path("player.age").entity(Integer.class).isEqualTo(25)
                    .path("player.user.id").entity(String.class).isEqualTo(USER_ID);
        }
    }

    @Nested
    class CreatePlayerErrors {

        @Test
        void createPlayer_duplicate_returnsPlayerAlreadyExistsError() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            String createMutation = """
                    mutation {
                        createPlayer(input: { age: 25 }) {
                            ... on CreatePlayerResponse {
                                player { id }
                            }
                            ... on PlayerAlreadyExistsError {
                                __typename
                            }
                        }
                    }
                    """;

            // First create succeeds
            tester.document(createMutation)
                    .execute()
                    .path("createPlayer.player.id").hasValue();

            // Second create returns error
            tester.document(createMutation)
                    .execute()
                    .path("createPlayer.__typename").entity(String.class).isEqualTo("PlayerAlreadyExistsError");
        }
    }

    @Nested
    class UpdatePlayer {

        @Test
        void updatePlayer_changesFields() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            // Create first
            String playerId = tester.document("""
                    mutation {
                        createPlayer(input: { age: 25, height: 180.5 }) {
                            ... on CreatePlayerResponse {
                                player { id }
                            }
                        }
                    }
                    """)
                    .execute()
                    .path("createPlayer.player.id").entity(String.class).get();

            // Update
            tester.document("""
                    mutation($id: ID!) {
                        updatePlayer(input: { id: $id, age: 26, weight: 80.0 }) {
                            ... on UpdatePlayerResponse {
                                player {
                                    id
                                    age
                                    height
                                    weight
                                }
                            }
                            ... on PlayerNotFoundError {
                                __typename
                            }
                        }
                    }
                    """)
                    .variable("id", playerId)
                    .execute()
                    .path("updatePlayer.player.age").entity(Integer.class).isEqualTo(26)
                    .path("updatePlayer.player.height").entity(Float.class).isEqualTo(180.5f)
                    .path("updatePlayer.player.weight").entity(Float.class).isEqualTo(80.0f);
        }
    }

    @Nested
    class DeletePlayer {

        @Test
        void deletePlayer_removesPlayer() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            // Create
            String playerId = tester.document("""
                    mutation {
                        createPlayer(input: { age: 25 }) {
                            ... on CreatePlayerResponse {
                                player { id }
                            }
                        }
                    }
                    """)
                    .execute()
                    .path("createPlayer.player.id").entity(String.class).get();

            // Delete
            tester.document("""
                    mutation($id: ID!) {
                        deletePlayer(input: { id: $id }) {
                            ... on DeletePlayerResponse {
                                id
                            }
                            ... on PlayerNotFoundError {
                                __typename
                            }
                        }
                    }
                    """)
                    .variable("id", playerId)
                    .execute()
                    .path("deletePlayer.id").entity(String.class).isEqualTo(playerId);

            // Query should return null
            tester.document("""
                    query($id: ID!) {
                        player(id: $id) {
                            id
                        }
                    }
                    """)
                    .variable("id", playerId)
                    .execute()
                    .path("player").valueIsNull();
        }
    }

    @Nested
    class CurrentPlayer {

        @Test
        void currentPlayer_returnsAuthenticatedUsersPlayer() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            // Create player
            tester.document("""
                    mutation {
                        createPlayer(input: { age: 30 }) {
                            ... on CreatePlayerResponse {
                                player { id }
                            }
                        }
                    }
                    """)
                    .execute()
                    .path("createPlayer.player.id").hasValue();

            // currentPlayer query
            tester.document("""
                    query {
                        currentPlayer {
                            age
                            user {
                                id
                            }
                        }
                    }
                    """)
                    .execute()
                    .path("currentPlayer.age").entity(Integer.class).isEqualTo(30)
                    .path("currentPlayer.user.id").entity(String.class).isEqualTo(USER_ID);
        }
    }
}
```

- [ ] **Step 2: Run the test**

Run: `./gradlew test --tests "com.wilton.playground.integration.PlayerIntegrationTest"`
Expected: ALL tests PASS.

If tests fail, debug the issue:
- Container startup? Check Docker is running.
- `JwtDecoder` mock not working? Check the `configureJwtDecoder()` setup.
- `truncateMappedObjects()` failing? Switch to `TRUNCATE ... CASCADE` via JdbcTemplate.
- Cerbos permission denied? Check that `player.yaml` policy allows `user` role to `create`.
- `LazyInitializationException`? This IS a bug to fix — the converter needs an open session.

- [ ] **Step 3: Commit**

```bash
git add src/test/java/com/wilton/playground/integration/PlayerIntegrationTest.java
git commit -m "feat: add PlayerIntegrationTest with full CRUD integration tests"
```

---

## Chunk 2: Game Integration Tests (Phase 2)

### Task 4: GameIntegrationTest — CRUD and lifecycle

**Files:**
- Create: `src/test/java/com/wilton/playground/integration/GameIntegrationTest.java`

**References:**
- Schema: `src/main/resources/graphql/game.graphqls`
- Schema: `src/main/resources/graphql/schema.graphqls:127-143` (game queries), `schema.graphqls:225-307` (game mutations)
- Controller: `src/main/java/com/wilton/playground/core/controller/GameController.java`
- Service: `src/main/java/com/wilton/playground/core/service/GameService.java`
- Service: `src/main/java/com/wilton/playground/core/service/GameLifecycleService.java`

- [ ] **Step 1: Write createGame test for each sport type**

Tests `createGame` with Basketball, Tennis, and Football sport types. Verifies:
- Game is created with correct sport type, status (SCHEDULED), visibility
- Sport-specific metadata is created (e.g., Basketball periods, Tennis best_of)
- `Game.metadata` `@BatchMapping` resolves the correct union type (`BasketballGameMetadata`, `TennisGameMetadata`, `FootballGameMetadata`)
- The authenticated user becomes the game OWNER (via `GameMember`)

```java
@Nested
class CreateGame {
    @Test
    void createBasketballGame_returnsGameWithMetadata() {
        HttpGraphQlTester tester = authenticatedTester(OWNER_ID);
        tester.document("""
                mutation {
                    createGame(input: {
                        basketball: {
                            startDate: "2026-04-01T18:00:00Z"
                            metadata: { subtype: FIVE_ON_FIVE }
                            description: "Pickup game"
                            visibility: PUBLIC
                        }
                    }) {
                        ... on CreateGameResponse {
                            game {
                                id
                                sportType
                                gameStatus
                                description
                                metadata {
                                    ... on BasketballGameMetadata {
                                        subtype
                                        periods
                                    }
                                }
                            }
                        }
                        ... on InvalidSportConfigError { __typename }
                    }
                }
                """)
                .execute()
                .path("createGame.game.sportType").entity(String.class).isEqualTo("BASKETBALL")
                .path("createGame.game.gameStatus").entity(String.class).isEqualTo("SCHEDULED")
                .path("createGame.game.metadata.subtype").entity(String.class).isEqualTo("FIVE_ON_FIVE");
    }
    // Similar tests for Tennis and Football
}
```

- [ ] **Step 2: Write game query test**

Test `game(id)` query returning full game with nested fields. Test `games(input)` with filtering by sportType and pagination.

- [ ] **Step 3: Write updateGame and deleteGame tests**

Test field updates. Test delete with cascade verification (after adding participants in later tasks).

- [ ] **Step 4: Write game lifecycle tests**

```java
@Nested
class Lifecycle {
    @Test
    void fullLifecycle_scheduledToCompleteToFinalized() {
        // Create game → startGame → endGame → finalizeGameResults
        // Verify status transitions: SCHEDULED → IN_PROGRESS → COMPLETE
        // Verify resultsFinalized flips to true
    }

    @Test
    void startGame_whenAlreadyInProgress_returnsInvalidStatusTransitionError() {
        // Create → start → start again → expect InvalidGameStatusTransitionError
    }

    @Test
    void unfinalizeGameResults_afterFinalize_allowsReFinalization() {
        // Create → start → end → finalize → unfinalize → verify resultsFinalized=false
    }
}
```

- [ ] **Step 5: Run tests**

Run: `./gradlew test --tests "com.wilton.playground.integration.GameIntegrationTest"`
Expected: ALL PASS.

- [ ] **Step 6: Commit**

```bash
git add src/test/java/com/wilton/playground/integration/GameIntegrationTest.java
git commit -m "feat: add GameIntegrationTest with CRUD and lifecycle tests"
```

---

### Task 5: GameParticipantIntegrationTest

**Files:**
- Create: `src/test/java/com/wilton/playground/integration/GameParticipantIntegrationTest.java`

**References:**
- Controller: `src/main/java/com/wilton/playground/core/controller/GameParticipantController.java`
- Schema: `src/main/resources/graphql/game.graphqls` (GameParticipant, TeamInstance, IndividualParticipant types)

- [ ] **Step 1: Write team participant tests**

Test adding a team participant (`addGameParticipant` with team data), adding players to the team (`addPlayerToTeamInstance`), removing players, and removing the team participant. Verify:
- `Game.participants` `@SchemaMapping` resolves correctly with pagination
- `TeamInstance.players` `@BatchMapping` returns the correct players
- `TeamInstance.metadata` `@BatchMapping` resolves sport-specific metadata union

- [ ] **Step 2: Write individual participant tests**

Test adding individual participants. Verify unique constraint (same player can't join twice). Verify `IndividualParticipant.player` `@BatchMapping`.

- [ ] **Step 3: Write participant metadata tests (converter-in-transaction validation)**

This is the key test from the spec that catches `LazyInitializationException`:
- Create a basketball game with a team participant
- Query `Game { participants { edges { node { ... on TeamInstance { metadata { ... on BasketballParticipantMetadata { score } } } } } } }`
- This exercises the `@BatchMapping` → converter chain that lazy-loads metadata associations
- If the converter runs outside a transaction/session, this test will fail with `LazyInitializationException`

- [ ] **Step 4: Run and commit**

Run: `./gradlew test --tests "com.wilton.playground.integration.GameParticipantIntegrationTest"`

```bash
git add src/test/java/com/wilton/playground/integration/GameParticipantIntegrationTest.java
git commit -m "feat: add GameParticipantIntegrationTest for participants and metadata"
```

---

### Task 6: GameMemberIntegrationTest — Cerbos policy verification

**Files:**
- Create: `src/test/java/com/wilton/playground/integration/GameMemberIntegrationTest.java`

**References:**
- Controller: `src/main/java/com/wilton/playground/core/controller/GameMemberController.java`
- Cerbos policy: `cerbos/policies/game.yaml`

- [ ] **Step 1: Write editor management tests with Cerbos**

```java
@Nested
class EditorManagement {
    @Test
    void owner_canAddEditor() {
        // Owner creates game, adds another user as editor → success
    }

    @Test
    void editor_cannotAddEditor() {
        // Owner creates game, adds user2 as editor
        // User2 tries to add user3 as editor → should be denied by Cerbos
    }

    @Test
    void owner_canTransferOwnership() {
        // Owner creates game, transfers to user2
        // user2 is now owner, original user becomes editor
    }
}
```

These tests verify the real Cerbos container evaluates `game.yaml` policies correctly:
- `add_editor` / `remove_editor` / `transfer_ownership` require `game_owner` derived role
- The derived role checks `request.resource.attr.game_owner_id == request.principal.id`

- [ ] **Step 2: Run and commit**

Run: `./gradlew test --tests "com.wilton.playground.integration.GameMemberIntegrationTest"`

```bash
git add src/test/java/com/wilton/playground/integration/GameMemberIntegrationTest.java
git commit -m "feat: add GameMemberIntegrationTest for Cerbos policy verification"
```

---

### Task 6b: LivestreamIntegrationTest

**Files:**
- Create: `src/test/java/com/wilton/playground/integration/LivestreamIntegrationTest.java`

**References:**
- Controller: `src/main/java/com/wilton/playground/core/controller/LivestreamController.java`
- Schema: `src/main/resources/graphql/livestream.graphqls`

- [ ] **Step 1: Write livestream tests**

```java
@Nested
class LivestreamLifecycle {
    @Test
    void startLivestream_thenEndLivestream() {
        // Create game → startLivestream (YouTube URL) → verify LIVE status
        // endLivestream → verify COMPLETE status
    }

    @Test
    void startLivestream_duplicate_returnsError() {
        // Same user starts two livestreams for same game → unique constraint violation
    }
}

@Nested
class CascadeDelete {
    @Test
    void deleteGame_removesLivestreams() {
        // Create game + livestream → delete game → verify livestream removed via repository
    }
}
```

- [ ] **Step 2: Run and commit**

Run: `./gradlew test --tests "com.wilton.playground.integration.LivestreamIntegrationTest"`

```bash
git add src/test/java/com/wilton/playground/integration/LivestreamIntegrationTest.java
git commit -m "feat: add LivestreamIntegrationTest for livestream lifecycle and cascade"
```

---

### Task 6c: FeedIntegrationTest

**Files:**
- Create: `src/test/java/com/wilton/playground/integration/FeedIntegrationTest.java`

**References:**
- Controller: `src/main/java/com/wilton/playground/core/controller/FeedController.java`
- Schema: `src/main/resources/graphql/schema.graphqls` (friendsActivityFeed query)

- [ ] **Step 1: Write feed test**

```java
@Test
void friendsActivityFeed_showsFriendGames() {
    // user1 and user2 become friends (sendFriendRequest + accept)
    // user2 creates a game
    // user1 queries friendsActivityFeed → should include user2's game
}

@Test
void friendsActivityFeed_excludesNonFriendGames() {
    // user3 (not friend of user1) creates a game
    // user1 queries friendsActivityFeed → should NOT include user3's game
}
```

- [ ] **Step 2: Run and commit**

Run: `./gradlew test --tests "com.wilton.playground.integration.FeedIntegrationTest"`

```bash
git add src/test/java/com/wilton/playground/integration/FeedIntegrationTest.java
git commit -m "feat: add FeedIntegrationTest for friends activity feed"
```

---

## Chunk 3: User & Notification Module Tests (Phases 3-4)

### Task 7: FriendshipIntegrationTest

**Files:**
- Create: `src/test/java/com/wilton/playground/integration/FriendshipIntegrationTest.java`

**References:**
- Controller: `src/main/java/com/wilton/playground/user/controller/FriendController.java`
- Schema: `src/main/resources/graphql/user.graphqls`
- Domain: `src/main/java/com/wilton/playground/user/domain/Friendship.java`

- [ ] **Step 1: Write friendship lifecycle tests**

```java
@Nested
class FriendshipLifecycle {
    @Test
    void sendAcceptUnfriend_fullCycle() {
        // user1 sends request to user2 → user2 accepts → user1 unfriends
        // Verify status transitions: PENDING → ACCEPTED → removed
    }

    @Test
    void sendDecline_returnsToNoRelationship() {
        // user1 sends → user2 declines → verify no friendship exists
    }

    @Test
    void cancelFriendRequest_removesPendingRequest() {
        // user1 sends → user1 cancels → verify removed
    }

    @Test
    void sendFriendRequest_toSelf_returnsSelfActionError() {
        // user1 sends to user1 → SelfActionError
    }

    @Test
    void sendFriendRequest_duplicate_returnsFriendshipAlreadyExistsError() {
        // user1 sends → user1 sends again → error
    }
}
```

- [ ] **Step 2: Write blocking tests**

```java
@Nested
class Blocking {
    @Test
    void blockUser_preventsInteraction() {
        // user1 blocks user2 → verify blocked context propagates
    }

    @Test
    void unblockUser_restoresAccess() {
        // block then unblock → verify friendship can be re-established
    }
}
```

- [ ] **Step 3: Run and commit**

Run: `./gradlew test --tests "com.wilton.playground.integration.FriendshipIntegrationTest"`

```bash
git add src/test/java/com/wilton/playground/integration/FriendshipIntegrationTest.java
git commit -m "feat: add FriendshipIntegrationTest with lifecycle and blocking tests"
```

---

### Task 8: UserIntegrationTest

**Files:**
- Create: `src/test/java/com/wilton/playground/integration/UserIntegrationTest.java`

**References:**
- Controller: `src/main/java/com/wilton/playground/user/controller/UserController.java`
- Schema: `src/main/resources/graphql/user.graphqls`

- [ ] **Step 1: Write user query tests**

```java
@Test
void me_returnsCurrentUser() {
    // Authenticate as user1 → query `me` → verify returns CurrentUser with correct fields
}

@Test
void user_byId_returnsUser() {
    // Authenticate as user1 → query `user(id)` for user2 → verify User type returned
}

@Test
void searchUsers_byUsername_findsTrigram() {
    // Create users with known usernames → searchUsers with partial match → verify trigram similarity works
}

@Test
void userPlayerBatchMapping_resolvesCorrectly() {
    // Create user + player → query User.player → verify bidirectional resolution
}
```

- [ ] **Step 2: Run and commit**

Run: `./gradlew test --tests "com.wilton.playground.integration.UserIntegrationTest"`

```bash
git add src/test/java/com/wilton/playground/integration/UserIntegrationTest.java
git commit -m "feat: add UserIntegrationTest with query and batch mapping tests"
```

---

### Task 9: ChatRoomIntegrationTest

**Files:**
- Create: `src/test/java/com/wilton/playground/integration/ChatRoomIntegrationTest.java`

**References:**
- Controller: `src/main/java/com/wilton/playground/notification/controller/ChatRoomController.java`
- Schema: `src/main/resources/graphql/chat.graphqls`

- [ ] **Step 1: Write chat room tests**

```java
@Nested
class DirectMessage {
    @Test
    void createDirectMessage_betweenTwoUsers() { /* ... */ }

    @Test
    void createDirectMessage_blockedUser_returnsError() { /* ... */ }
}

@Nested
class GroupChat {
    @Test
    void createGroupChat_withMembers() { /* ... */ }

    @Test
    void addAndRemoveMembers() { /* ... */ }

    @Test
    void updateMemberRole_ownerPromotesToAdmin() { /* ... */ }

    @Test
    void ownerCannotLeave_returnsOwnerCannotLeaveError() { /* ... */ }
}
```

- [ ] **Step 2: Run and commit**

Run: `./gradlew test --tests "com.wilton.playground.integration.ChatRoomIntegrationTest"`

```bash
git add src/test/java/com/wilton/playground/integration/ChatRoomIntegrationTest.java
git commit -m "feat: add ChatRoomIntegrationTest for DM and group chat operations"
```

---

### Task 10: ChatMessageIntegrationTest

**Files:**
- Create: `src/test/java/com/wilton/playground/integration/ChatMessageIntegrationTest.java`

**References:**
- Controller: `src/main/java/com/wilton/playground/notification/controller/ChatMessageController.java`
- Schema: `src/main/resources/graphql/chat.graphqls`

- [ ] **Step 1: Write message CRUD tests**

Test send → update → delete message flow. Verify SINGLE_TABLE inheritance (TextChatMessage discriminator). Verify reply threading. Verify soft delete (deletedDate set, content not returned). Verify bottom-up pagination (ASC sort, `last`/`before`).

- [ ] **Step 2: Run and commit**

```bash
git add src/test/java/com/wilton/playground/integration/ChatMessageIntegrationTest.java
git commit -m "feat: add ChatMessageIntegrationTest for message CRUD and threading"
```

---

### Task 10b: NotificationIntegrationTest

**Files:**
- Create: `src/test/java/com/wilton/playground/integration/NotificationIntegrationTest.java`

**References:**
- Controller: `src/main/java/com/wilton/playground/notification/controller/NotificationController.java`
- Listener: `src/main/java/com/wilton/playground/core/listener/GameNotificationListener.java`
- Schema: `src/main/resources/graphql/user.graphqls` (notification types)

- [ ] **Step 1: Write notification tests**

```java
@Test
void gameStart_createsNotificationsForParticipants() {
    // Create game with participants → startGame
    // GameNotificationListener fires @Async → creates notifications
    // Query notifications for participant user → verify notification exists
    // NOTE: @Async means notification creation is async — may need brief wait or Awaitility
}

@Test
void readNotifications_marksAsRead() {
    // Create notification (via game start) → readNotifications mutation
    // Query notifications → verify isRead=true
}
```

- [ ] **Step 2: Run and commit**

Run: `./gradlew test --tests "com.wilton.playground.integration.NotificationIntegrationTest"`

```bash
git add src/test/java/com/wilton/playground/integration/NotificationIntegrationTest.java
git commit -m "feat: add NotificationIntegrationTest for event-driven notifications"
```

---

## Chunk 4: Statistics & Edge Cases (Phases 5-6)

### Task 11: BasketballBoxScoreIntegrationTest

**Files:**
- Create: `src/test/java/com/wilton/playground/integration/BasketballBoxScoreIntegrationTest.java`

**References:**
- Controller: `src/main/java/com/wilton/playground/statistic/controller/BasketballBoxScoreController.java`
- Schema: `src/main/resources/graphql/statistics.graphqls`
- Listener: `src/main/java/com/wilton/playground/core/listener/GameEventBridgeListener.java`

- [ ] **Step 1: Write box score tests**

```java
@Test
void saveBoxScore_thenQuery_returnsDerivedFields() {
    // Create game + player + team participant
    // Save box score with raw stats (FGM, FGA, 3PM, 3PA, FTM, FTA, etc.)
    // Query basketballBoxScores → verify derived fields (FG%, 3P%, FT%, total rebounds, points)
}

@Test
void saveBoxScores_bulk_savesMultipleAtOnce() {
    // Save multiple box scores in one mutation → verify all saved
}

@Test
void saveBoxScore_duplicatePlayerGame_returnsError() {
    // Save once → save again for same player+game → unique constraint error
}
```

- [ ] **Step 2: Write cross-module event test**

```java
@Test
void saveBoxScore_publishesBasketballScoreChangeEvent() {
    // Save box score → verify that BasketballScoreChangeApplicationEvent is published
    // → GameEventBridgeListener converts to BoxScoreSavedEvent
    // (Verify indirectly via subscription or by checking event publication table)
}
```

- [ ] **Step 3: Run and commit**

```bash
git add src/test/java/com/wilton/playground/integration/BasketballBoxScoreIntegrationTest.java
git commit -m "feat: add BasketballBoxScoreIntegrationTest for stats and cross-module events"
```

---

### Task 12: Add pagination and edge case tests to existing integration test classes

**Files:**
- Modify: All existing integration test classes (add `@Nested class Pagination` and `@Nested class EdgeCases` where appropriate)

- [ ] **Step 1: Add pagination tests**

Add cursor-based pagination tests to `GameIntegrationTest`, `FriendshipIntegrationTest`, and `ChatMessageIntegrationTest`:

```java
@Nested
class Pagination {
    @Test
    void games_firstAfter_topDown_returnsCorrectPage() {
        // Create 5 games → query first:2 → verify hasNextPage=true
        // Use after cursor → query next page → verify correct games returned
    }

    @Test
    void chatMessages_lastBefore_bottomUp_returnsCorrectPage() {
        // Create 5 messages → query last:2 → verify hasPreviousPage=true
        // Use before cursor → query previous page → verify ASC order
    }
}
```

- [ ] **Step 2: Add cascade delete tests**

```java
@Test
void deleteGame_cascadesRemovalOfAllChildren() {
    // Create game with participants, teams, players, livestream, members
    // Delete game → verify all children removed from DB via repository queries
}
```

- [ ] **Step 3: Add unique constraint violation tests**

Verify domain error mapping for:
- Duplicate player for same user
- Duplicate friendship
- Duplicate game member

- [ ] **Step 4: Run full test suite**

Run: `./gradlew test`
Expected: ALL tests pass (both existing unit/slice tests and new integration tests).

- [ ] **Step 5: Commit**

```bash
git add src/test/java/com/wilton/playground/integration/
git commit -m "feat: add pagination, cascade, and constraint violation integration tests"
```

---

## Implementation Notes

### Debugging Common Issues

| Symptom | Cause | Fix |
|---------|-------|-----|
| `BeanCreationException` for S3Client | AWS SDK tries to find credentials | Verify `@MockitoBean S3Client` is on `AbstractIntegrationTest` |
| `LazyInitializationException` | Converter accesses lazy relation outside session | Add `@Transactional` to the service method or use `@EntityGraph` |
| `truncateMappedObjects()` fails | Hibernate version incompatibility | Fallback: `jdbcTemplate.execute("TRUNCATE table1, table2 ... CASCADE")` |
| Cerbos permission denied | Policy attributes don't match | Check `cerbos/policies/*.yaml` derived roles and attribute names |
| Context loads but tests time out | Container startup too slow | Increase timeout, verify Docker daemon performance |
| Second test class creates new context | Subclass adds extra `@MockitoBean` | Move ALL mocks to `AbstractIntegrationTest` base class |

### CerbosContainer Details

`CerbosContainer` is confirmed present in `dev.cerbos:cerbos-sdk-java:0.18.0` at `dev.cerbos.sdk.CerbosContainer`. Verified by inspecting the jar directly. Key API:
- `CerbosContainer()` — uses `ghcr.io/cerbos/cerbos:latest`
- `CerbosContainer(String version)` — uses specific version tag
- `getTarget()` — returns gRPC connection string (e.g., `localhost:32789`)
- `getGrpcPort()` / `getHttpPort()` — mapped ports
- Extends `GenericContainer<CerbosContainer>`, so all Testcontainers methods (`.withClasspathResourceMapping`, `.withFileSystemBind`, `.withLogConsumer`) are available.

### Test Execution Order

Tests within a class are independent (table truncation between each test). Tests across classes share the same Spring context and containers. No ordering dependencies between test classes.
