package com.wilton.playground.integration;

import static org.mockito.Mockito.when;

import dev.cerbos.sdk.CerbosContainer;
import jakarta.persistence.EntityManagerFactory;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.awaitility.Awaitility;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.AfterEach;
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
import org.testcontainers.containers.BindMode;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/**
 * Base class for all {@code @SpringBootTest} integration tests.
 *
 * <p>Provides a full Spring context with:
 * <ul>
 *   <li>PostGIS TestContainer (singleton per JVM, shared across all subclasses)</li>
 *   <li>Cerbos TestContainer with real policies mounted from {@code cerbos/policies}</li>
 *   <li>Mocked {@link JwtDecoder} — use {@link #authenticatedTester} to create authenticated requests</li>
 *   <li>Mocked AWS S3 beans</li>
 *   <li>{@link HttpGraphQlTester} for executing GraphQL operations over HTTP</li>
 * </ul>
 *
 * <p>Each test method gets a clean database via table truncation in {@code @AfterEach}.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@AutoConfigureHttpGraphQlTester
public abstract class AbstractIntegrationTest {

    private static final String TOKEN_PREFIX = "test-token-";
    private static final String POLICIES_PATH =
            Paths.get("cerbos/policies").toAbsolutePath().toString();

    @ServiceConnection
    @SuppressWarnings("resource")
    private static final PostgreSQLContainer postgres = new PostgreSQLContainer(
            DockerImageName.parse("postgis/postgis:18-3.6").asCompatibleSubstituteFor("postgres"));

    private static final CerbosContainer cerbos =
            new CerbosContainer("0.50.0").withFileSystemBind(POLICIES_PATH, "/policies", BindMode.READ_ONLY);

    static {
        postgres.start();
        cerbos.start();
    }

    @DynamicPropertySource
    static void cerbosProperties(DynamicPropertyRegistry registry) {
        registry.add("playground.cerbos.server.url", cerbos::getTarget);
    }

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @MockitoBean
    @SuppressWarnings("unused")
    private S3Client s3Client;

    @MockitoBean
    @SuppressWarnings("unused")
    private S3Presigner s3Presigner;

    @Autowired
    protected HttpGraphQlTester graphQlTester;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @AfterEach
    void truncateAllTables() {
        entityManagerFactory.unwrap(SessionFactory.class).getSchemaManager().truncateMappedObjects();
    }

    /**
     * Returns an {@link HttpGraphQlTester} with a Bearer token for the given user ID.
     * Uses the user ID as both the subject and preferred_username claims.
     */
    protected HttpGraphQlTester authenticatedTester(String userId) {
        return authenticatedTester(userId, userId);
    }

    /**
     * Provisions a user by executing the {@code me} query, which triggers auto-creation
     * of the user record from the JWT claims. Use this when a test needs a second (or third)
     * user to already exist before the main action under test.
     */
    protected void provisionUser(HttpGraphQlTester tester) {
        tester.document("query { me { id } }").execute().path("me.id").hasValue();
    }

    /**
     * Returns the player ID for the authenticated user.
     * Players are auto-created with users, so this always succeeds for provisioned users.
     */
    protected String getPlayerIdForUser(HttpGraphQlTester tester) {
        return tester.document("query { me { player { id } } }")
                .execute()
                .path("me.player.id")
                .entity(String.class)
                .get();
    }

    /**
     * Creates a tennis singles game and returns its ID.
     */
    protected String createTennisSinglesGameAndGetId(HttpGraphQlTester tester) {
        return tester.document("""
                        mutation {
                          createGame(input: { tennis: {
                            startDate: "2026-04-01T18:00:00Z",
                            metadata: { format: SINGLES }
                          }}) {
                            ... on CreateGameResponse {
                              game { id }
                            }
                          }
                        }
                        """)
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    /**
     * Sends a friend request and accepts it, establishing a friendship between two users.
     */
    protected void makeFriends(
            HttpGraphQlTester requester, String requesterId, HttpGraphQlTester addressee, String addresseeId) {
        requester
                .document("""
                        mutation {
                          sendFriendRequest(input: { userId: "%s" }) {
                            ... on SendFriendRequestResponse {
                              friendship { status }
                            }
                          }
                        }
                        """.formatted(addresseeId))
                .execute()
                .path("sendFriendRequest.friendship.status")
                .entity(String.class)
                .isEqualTo("PENDING");

        addressee
                .document("""
                        mutation {
                          acceptFriendRequest(input: { requesterId: "%s" }) {
                            ... on AcceptFriendRequestResponse {
                              friendship { status }
                            }
                          }
                        }
                        """.formatted(requesterId))
                .execute()
                .path("acceptFriendRequest.friendship.status")
                .entity(String.class)
                .isEqualTo("ACCEPTED");
    }

    /**
     * Returns an {@link HttpGraphQlTester} with a Bearer token for the given user ID and username.
     * Stubs the mocked {@link JwtDecoder} to return the corresponding JWT.
     */
    protected HttpGraphQlTester authenticatedTester(String userId, String username) {
        String token = TOKEN_PREFIX + userId;
        when(jwtDecoder.decode(token)).thenReturn(buildTestJwt(userId, username));
        return graphQlTester.mutate().header("Authorization", "Bearer " + token).build();
    }

    /**
     * Polls the {@code notifications} query until the expected number of notifications appear,
     * or fails after 5 seconds. Use this before detailed notification assertions to account for
     * the async nature of {@code @ApplicationModuleListener} (which is {@code @Async} +
     * {@code @TransactionalEventListener(AFTER_COMMIT)}).
     */
    protected void awaitNotificationCount(HttpGraphQlTester tester, int expectedCount) {
        Awaitility.await()
                .atMost(Duration.ofSeconds(5))
                .pollInterval(Duration.ofMillis(200))
                .untilAsserted(() -> tester.document("""
                                query {
                                  notifications(first: 10) {
                                    edges { node { id } }
                                  }
                                }
                                """)
                        .execute()
                        .path("notifications.edges")
                        .entityList(Object.class)
                        .hasSize(expectedCount));
    }

    private static Jwt buildTestJwt(String userId, String username) {
        Instant now = Instant.now();
        return Jwt.withTokenValue(TOKEN_PREFIX + userId)
                .header("alg", "none")
                .subject(userId)
                .claim("preferred_username", username)
                .claim("email", username + "@test.example.com")
                .claim("given_name", "Test")
                .claim("family_name", "User")
                .claim("resource_access", Map.of("playground", Map.of("roles", List.of("user"))))
                .issuedAt(now)
                .expiresAt(now.plusSeconds(3600))
                .build();
    }
}
