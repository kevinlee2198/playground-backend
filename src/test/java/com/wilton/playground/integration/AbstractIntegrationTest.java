package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import dev.cerbos.sdk.CerbosContainer;
import jakarta.persistence.EntityManagerFactory;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.awaitility.Awaitility;
import org.awaitility.core.ConditionTimeoutException;
import org.hibernate.SessionFactory;
import org.hibernate.StatelessSession;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.graphql.test.autoconfigure.tester.AutoConfigureHttpGraphQlTester;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.graphql.client.WebSocketGraphQlClientInterceptor;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.graphql.test.tester.WebSocketGraphQlTester;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.reactive.socket.client.ReactorNettyWebSocketClient;
import org.testcontainers.containers.BindMode;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import reactor.core.publisher.Mono;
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
 *   <li>Mocked {@link JavaMailSender} — no SMTP server needed in tests</li>
 *   <li>{@link HttpGraphQlTester} for executing GraphQL operations over HTTP</li>
 * </ul>
 *
 * <p>Each test method gets a clean database via table truncation in {@code @AfterEach}.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@AutoConfigureHttpGraphQlTester
public abstract class AbstractIntegrationTest {

    /** {@code playground.api-base-url} for every integration test; feed URLs start with it. */
    protected static final String API_BASE_URL = "https://api.playground.test";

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
        // Jobs and triggers still register (so an invalid cron fails startup), but nothing fires
        // mid-test. Tests drive the job services directly with a chosen "now".
        registry.add("spring.quartz.auto-startup", () -> "false");
        registry.add("playground.api-base-url", () -> API_BASE_URL);
        registry.add("playground.ical.feed-hmac-keys.v1", () -> "integration-test-ical-feed-hmac-key-0123456789");
    }

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @MockitoBean
    @SuppressWarnings("unused")
    private S3Client s3Client;

    @MockitoBean
    @SuppressWarnings("unused")
    private S3Presigner s3Presigner;

    @MockitoBean
    @SuppressWarnings("unused")
    private JavaMailSender javaMailSender;

    @Autowired
    protected HttpGraphQlTester graphQlTester;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @LocalServerPort
    private int port;

    private final List<WebSocketGraphQlTester> activeWsTesters = new ArrayList<>();

    @AfterEach
    void cleanup() {
        for (WebSocketGraphQlTester tester : activeWsTesters) {
            try {
                tester.stop().block(Duration.ofSeconds(5));
            } catch (Exception ignored) {
                // Session may already be closed (e.g., server sent 4403 on JWT expiry)
            }
        }
        activeWsTesters.clear();
        // Async @ApplicationModuleListener transactions can still be in flight when a test returns.
        // Truncating while one runs can deadlock: TRUNCATE holds event_publication and waits on the
        // domain tables the listener holds, while the listener waits on event_publication to mark
        // completion. Drain publications first so no listener transaction overlaps the TRUNCATE.
        awaitEventPublicationsDrained();
        // truncateMappedObjects() fails once non-JPA league tables reference JPA-mapped tables via FK.
        // Use TRUNCATE ... CASCADE so FK-referencing tables are cleared together with mapped tables.
        try (StatelessSession session =
                entityManagerFactory.unwrap(SessionFactory.class).openStatelessSession()) {
            session.doWork(conn -> {
                conn.createStatement()
                        .execute("TRUNCATE TABLE baseball_batting_stats, baseball_fielding_stats,"
                                + " baseball_game_metadata, baseball_pitching_stats,"
                                + " baseball_team_metadata, basketball_game_metadata,"
                                + " basketball_individual_metadata, basketball_stats,"
                                + " basketball_team_metadata, casual_group, chat_message, chat_room,"
                                + " chat_room_member, event_publication, follow, follow_request,"
                                + " football_defensive_stats, football_game_metadata,"
                                + " football_offensive_stats, football_special_teams_stats,"
                                + " football_team_metadata, game, game_invitation, game_media,"
                                + " game_member, group_membership, group_player, guest_participant,"
                                + " individual_participant, invitation, invite_link,"
                                + " invite_link_redemption, league, league_membership,"
                                + " league_player, league_team, league_team_roster, location,"
                                + " notification, organization, organization_admin,"
                                + " pickleball_game_metadata, pickleball_game_score,"
                                + " pickleball_individual_metadata, pickleball_stats,"
                                + " pickleball_team_metadata, playground_user,"
                                + " resource_metadata, team_instance, team_instance_guests,"
                                + " team_instance_members, tennis_game_metadata,"
                                + " tennis_individual_metadata, tennis_set_score, tennis_stats,"
                                + " tennis_team_metadata, user_block, user_preferences,"
                                + " user_preferred_sport, volleyball_game_metadata,"
                                + " volleyball_set_score, volleyball_stats, volleyball_team_metadata"
                                + " CASCADE");
                // Sequences are deliberately NOT restarted. Hibernate's pooled optimizer keeps its
                // in-memory block across tests, so a restarted sequence makes it hand out ids <= 0 —
                // colliding with SecurityConstants.ANONYMOUS_USER_ID (-1) / SYSTEM_USER_ID (-2) for
                // whichever user happens to land there. Ids are opaque; tests must not rely on them.
            });
        }
    }

    /**
     * Waits until no Spring Modulith event publication is incomplete (excluding FAILED ones,
     * whose listener transaction has already ended). On timeout, proceeds anyway — a
     * permanently incomplete publication has no active transaction left to deadlock with,
     * and the TRUNCATE wipes its row.
     */
    private void awaitEventPublicationsDrained() {
        SessionFactory sessionFactory = entityManagerFactory.unwrap(SessionFactory.class);
        try {
            Awaitility.await()
                    .atMost(Duration.ofSeconds(5))
                    .pollInterval(Duration.ofMillis(50))
                    .until(() -> {
                        try (StatelessSession session = sessionFactory.openStatelessSession()) {
                            return session.doReturningWork(conn -> {
                                try (var rs = conn.createStatement()
                                        .executeQuery("SELECT count(*) FROM event_publication"
                                                + " WHERE completion_date IS NULL"
                                                + " AND COALESCE(status, '') <> 'FAILED'")) {
                                    rs.next();
                                    return rs.getLong(1) == 0L;
                                }
                            });
                        }
                    });
        } catch (ConditionTimeoutException _) {
            // Truncate anyway — see Javadoc.
        }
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
     * Queries {@code currentUser { id }} and returns the internal Long user ID.
     * Use this after provisioning a user to obtain the database-assigned ID.
     */
    protected Long getCurrentUserId(HttpGraphQlTester tester) {
        return tester.document("query { me { id } }")
                .execute()
                .path("me.id")
                .entity(Long.class)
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
     * Follows the target user and asserts the mutation succeeds.
     */
    protected void followUser(HttpGraphQlTester tester, Long targetUserId) {
        tester.document("""
                        mutation {
                          followUser(input: { userId: %d }) {
                            ... on FollowUserResponse {
                              user { id }
                            }
                          }
                        }
                        """.formatted(targetUserId))
                .execute()
                .path("followUser.user.id")
                .hasValue();
    }

    /**
     * Establishes a mutual follow between two users — each follows the other.
     */
    protected void makeMutualFollows(HttpGraphQlTester user1, Long user1Id, HttpGraphQlTester user2, Long user2Id) {
        followUser(user1, user2Id);
        followUser(user2, user1Id);
    }

    /**
     * Returns an {@link HttpGraphQlTester} with a Bearer token for the given user ID and username.
     * Stubs the mocked {@link JwtDecoder} to return the corresponding JWT.
     */
    protected HttpGraphQlTester authenticatedTester(String userId, String username) {
        return authenticatedTester(userId, username, username + "@test.example.com", false);
    }

    /**
     * Like {@link #authenticatedTester(String, String)} but with an explicit JWT {@code email} claim and
     * {@code email_verified} flag. The user is provisioned with that email on first request.
     */
    protected HttpGraphQlTester authenticatedTester(
            String userId, String username, String email, boolean emailVerified) {
        String token = TOKEN_PREFIX + userId;
        when(jwtDecoder.decode(token))
                .thenReturn(buildTestJwt(userId, username, email, emailVerified, Duration.ofSeconds(3600)));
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

    /**
     * Returns a {@link WebSocketGraphQlTester} that authenticates via {@code connection_init}
     * payload with a Bearer token for the given user ID. Uses the user ID as both the
     * subject and preferred_username claims.
     *
     * <p>The connection is tracked and automatically closed in {@code @AfterEach}.
     */
    protected WebSocketGraphQlTester authenticatedWsTester(String userId) {
        return authenticatedWsTester(userId, userId);
    }

    /**
     * Returns a {@link WebSocketGraphQlTester} that authenticates via {@code connection_init}
     * payload with a Bearer token for the given user ID and username.
     *
     * <p>Stubs the mocked {@link JwtDecoder} identically to {@link #authenticatedTester} —
     * the JWT flows through the real {@code AuthenticationGraphQlInterceptor.handleConnectionInitialization()}
     * and produces a real {@code PlaygroundPrincipal}.
     *
     * <p>The connection is tracked and automatically closed in {@code @AfterEach}.
     */
    protected WebSocketGraphQlTester authenticatedWsTester(String userId, String username) {
        return authenticatedWsTester(userId, username, username + "@test.example.com", false);
    }

    /**
     * Like {@link #authenticatedWsTester(String, String)} but with an explicit JWT {@code email} claim and
     * {@code email_verified} flag.
     */
    protected WebSocketGraphQlTester authenticatedWsTester(
            String userId, String username, String email, boolean emailVerified) {
        String token = TOKEN_PREFIX + userId;
        when(jwtDecoder.decode(token))
                .thenReturn(buildTestJwt(userId, username, email, emailVerified, Duration.ofSeconds(3600)));
        return buildAndStartWsTester(token);
    }

    /**
     * Returns a {@link WebSocketGraphQlTester} with a short-lived JWT for testing
     * token expiry enforcement. The {@code WebSocketExpiryScheduler} will close the
     * connection when the token expires.
     *
     * <p><strong>Stub ordering constraint:</strong> This method overwrites the
     * {@code jwtDecoder.decode()} stub for the given {@code userId}. Call
     * {@link #authenticatedTester} and complete all HTTP setup (user provisioning,
     * game creation, etc.) <em>before</em> calling this method.
     *
     * <p>The connection is tracked and automatically closed in {@code @AfterEach}.
     */
    protected WebSocketGraphQlTester shortLivedWsTester(String userId, Duration tokenValidity) {
        String token = TOKEN_PREFIX + userId;
        when(jwtDecoder.decode(token)).thenReturn(buildTestJwt(userId, userId, tokenValidity));
        return buildAndStartWsTester(token);
    }

    /**
     * Returns a {@link WebSocketGraphQlTester} with no authentication — the {@code connection_init}
     * payload contains no token. Use this to test that auth-protected subscriptions are rejected.
     *
     * <p>The connection is tracked and automatically closed in {@code @AfterEach}.
     */
    protected WebSocketGraphQlTester unauthenticatedWsTester() {
        return buildAndStartWsTester(null);
    }

    /**
     * Creates a {@link WebSocketGraphQlTester}, optionally adding a Bearer token interceptor
     * when {@code token} is non-null. Starts the connection and tracks it for cleanup.
     */
    private WebSocketGraphQlTester buildAndStartWsTester(String token) {
        WebSocketGraphQlTester.Builder<?> builder = WebSocketGraphQlTester.builder(
                URI.create("ws://localhost:" + port + "/graphql"), new ReactorNettyWebSocketClient());

        if (token != null) {
            builder.interceptor(new WebSocketGraphQlClientInterceptor() {
                @Override
                public Mono<Object> connectionInitPayload() {
                    return Mono.just(Map.of("Authorization", "Bearer " + token));
                }
            });
        }

        WebSocketGraphQlTester tester = builder.build();
        tester.start().block(Duration.ofSeconds(10));
        activeWsTesters.add(tester);
        return tester;
    }

    /**
     * Sends an unauthenticated plain-HTTP request to the running server, for non-GraphQL endpoints
     * such as {@code /ical}. Returns any status without throwing.
     */
    protected HttpResponse<String> http(String method, String pathAndQuery) {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + pathAndQuery))
                .method(method, HttpRequest.BodyPublishers.noBody())
                .build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    /**
     * Asserts a feed response is indistinguishable from the response for an unknown feed: same status, same body
     * (no events), same Content-Type and Cache-Control.
     */
    protected static void assertSameAsUnknownFeed(HttpResponse<String> unknownFeed, HttpResponse<String> response) {
        assertThat(response.statusCode()).isEqualTo(unknownFeed.statusCode());
        assertThat(response.body()).isEqualTo(unknownFeed.body()).doesNotContain("BEGIN:VEVENT");
        for (String header : List.of("Content-Type", "Cache-Control")) {
            assertThat(response.headers().allValues(header))
                    .isNotEmpty()
                    .isEqualTo(unknownFeed.headers().allValues(header));
        }
    }

    private static Jwt buildTestJwt(String userId, String username, Duration validity) {
        return buildTestJwt(userId, username, username + "@test.example.com", false, validity);
    }

    private static Jwt buildTestJwt(
            String userId, String username, String email, boolean emailVerified, Duration validity) {
        Instant now = Instant.now();
        return Jwt.withTokenValue(TOKEN_PREFIX + userId)
                .header("alg", "none")
                .subject(userId)
                .claim("preferred_username", username)
                .claim("email", email)
                .claim("email_verified", emailVerified)
                .claim("given_name", "Test")
                .claim("family_name", "User")
                .claim("resource_access", Map.of("playground", Map.of("roles", List.of("user"))))
                .issuedAt(now)
                .expiresAt(now.plus(validity))
                .build();
    }
}
