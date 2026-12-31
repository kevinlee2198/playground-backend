package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.repository.MembershipRows;
import com.wilton.playground.common.test.TestConstants;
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
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
import org.springframework.context.annotation.Import;
import org.springframework.graphql.client.WebSocketGraphQlClientInterceptor;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.graphql.test.tester.WebSocketGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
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

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@AutoConfigureHttpGraphQlTester
@Import({StatementCounter.class, RequestThreadResumption.class, RosterTestFixtures.class, MembershipRows.class})
public abstract class AbstractIntegrationTest {

    protected static final String API_BASE_URL = "https://api.playground.test";
    protected static final String WEB_ORIGIN = "https://playground.test";
    protected static final String CLIENT_ID = "playground";

    private static final String TOKEN_PREFIX = "test-token-";
    private static final String POLICIES_PATH =
            Paths.get("cerbos/policies").toAbsolutePath().toString();

    @ServiceConnection
    @SuppressWarnings("resource")
    private static final PostgreSQLContainer postgres = new PostgreSQLContainer(
                    DockerImageName.parse("postgis/postgis:18-3.6").asCompatibleSubstituteFor("postgres"))
            .withCommand(
                    "postgres", "-c", "fsync=off", "-c", "max_connections=300", "-c", "track_activity_query_size=4096");

    private static final CerbosContainer cerbos = new CerbosContainer("0.50.0")
            .withFileSystemBind(POLICIES_PATH, "/policies", BindMode.READ_ONLY)
            .waitingFor(new AnswersOnTheGrpcPort().withStartupTimeout(Duration.ofSeconds(20)))
            .withStartupAttempts(3);

    static {
        postgres.start();
        cerbos.start();
    }

    @DynamicPropertySource
    static void cerbosProperties(DynamicPropertyRegistry registry) {
        registry.add("playground.cerbos.server.url", cerbos::getTarget);
        registry.add("playground.cerbos.server.timeout", () -> "10s");
        registry.add("spring.quartz.auto-startup", () -> "false");
        registry.add("playground.api-base-url", () -> API_BASE_URL);
        registry.add("playground.cors.allowed-origins", () -> WEB_ORIGIN);
        registry.add("playground.security.client-id", () -> CLIENT_ID);
        registry.add("playground.ical.feed-hmac-keys.v1", () -> "integration-test-ical-feed-hmac-key-0123456789");
        registry.add("playground.map-search.api-key", () -> "");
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
    RosterTestFixtures rosters;

    @Autowired
    MembershipRows membershipRows;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private JdbcTemplate accounts;

    @LocalServerPort
    private int port;

    private final List<WebSocketGraphQlTester> activeWsTesters = new ArrayList<>();

    @AfterEach
    void cleanup() {
        for (WebSocketGraphQlTester tester : activeWsTesters) {
            try {
                tester.stop().block(Duration.ofSeconds(5));
            } catch (Exception ignored) {
            }
        }
        activeWsTesters.clear();
        // Async @ApplicationModuleListener transactions can still be in flight when a test returns.
        // Truncating while one runs can deadlock: TRUNCATE holds event_publication and waits on the
        // domain tables the listener holds, while the listener waits on event_publication to mark
        // completion. Drain publications first so no listener transaction overlaps the TRUNCATE.
        // The read of a subscription event runs to its end even after its subscriber has left, and can deadlock too.
        awaitEventPublicationsDrained();
        awaitOtherTransactionsEnded();
        try (StatelessSession session =
                entityManagerFactory.unwrap(SessionFactory.class).openStatelessSession()) {
            session.doWork(conn -> {
                conn.createStatement()
                        .execute("TRUNCATE TABLE baseball_batting_stats, baseball_fielding_stats,"
                                + " baseball_game_metadata, baseball_pitching_stats,"
                                + " basketball_game_metadata, basketball_stats,"
                                + " casual_group, chat_message, chat_room,"
                                + " chat_room_member, community, event_publication, follow, follow_request,"
                                + " football_defensive_stats, football_game_metadata,"
                                + " football_offensive_stats, football_special_teams_stats,"
                                + " game, game_invitation, game_media,"
                                + " game_member,"
                                + " invitation, invite_link,"
                                + " league,"
                                + " league_team, league_team_player,"
                                + " notification, organization,"
                                + " pickleball_game_metadata, pickleball_stats, playground_user,"
                                + " resource_metadata, sign_in_removal, soccer_game_metadata, soccer_stats,"
                                + " tennis_game_metadata,"
                                + " tennis_stats, user_block, user_preferences, venue,"
                                + " volleyball_game_metadata, volleyball_stats"
                                + " CASCADE");
                // Sequences are deliberately NOT restarted. Hibernate's pooled optimizer keeps its
                // in-memory block across tests, so a restarted sequence makes it hand out ids <= 0 —
                // colliding with SecurityConstants.ANONYMOUS_USER_ID (-1) / SYSTEM_USER_ID (-2) for
                // whichever user happens to land there. Ids are opaque; tests must not rely on them.
            });
        }
    }

    protected void awaitEventPublicationsDrained() {
        awaitNone("SELECT count(*) FROM event_publication"
                + " WHERE completion_date IS NULL"
                + " AND COALESCE(status, '') <> 'FAILED'");
    }

    private void awaitOtherTransactionsEnded() {
        awaitNone("SELECT count(*) FROM pg_stat_activity"
                + " WHERE datname = current_database() AND backend_type = 'client backend'"
                + " AND pid <> pg_backend_pid() AND state <> 'idle'");
    }

    private void awaitNone(String countQuery) {
        SessionFactory sessionFactory = entityManagerFactory.unwrap(SessionFactory.class);
        try {
            Awaitility.await()
                    .atMost(Duration.ofSeconds(5))
                    .pollDelay(Duration.ZERO)
                    .pollInterval(Duration.ofMillis(50))
                    .until(() -> {
                        try (StatelessSession session = sessionFactory.openStatelessSession()) {
                            return session.doReturningWork(conn -> {
                                try (var rs = conn.createStatement().executeQuery(countQuery)) {
                                    rs.next();
                                    return rs.getLong(1) == 0L;
                                }
                            });
                        }
                    });
        } catch (ConditionTimeoutException _) {
        }
    }

    protected HttpGraphQlTester authenticatedTester(String userId) {
        return authenticatedTester(userId, userId);
    }

    protected void provisionUser(HttpGraphQlTester tester) {
        tester.document("query { me { id } }").execute().path("me.id").hasValue();
    }

    protected Long getCurrentUserId(HttpGraphQlTester tester) {
        return tester.document("query { me { id } }")
                .execute()
                .path("me.id")
                .entity(Long.class)
                .get();
    }

    static LocalDateTime anHourAgo() {
        return LocalDateTime.now(ZoneOffset.UTC).minusHours(1).truncatedTo(ChronoUnit.SECONDS);
    }

    protected String createTennisSinglesGameAndGetId(HttpGraphQlTester tester) {
        return tester.document("""
                        mutation {
                          createGame(input: {
                            requestId: "%s", sport: { tennis: { format: SINGLES } },
                            localStart: "%s", timeZone: "UTC"
                          }) {
                            ... on CreateGameResponse {
                              game { id }
                            }
                          }
                        }
                        """.formatted(UUID.randomUUID(), anHourAgo()))
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    protected String createPublicBasketballGameAndGetId(HttpGraphQlTester tester) {
        return tester.document("""
                        mutation {
                          createGame(input: {
                            requestId: "%s", sport: { basketball: { format: FIVE_ON_FIVE } },
                            localStart: "%s", timeZone: "UTC", visibility: PUBLIC
                          }) {
                            ... on CreateGameResponse { game { id } }
                          }
                        }
                        """.formatted(UUID.randomUUID(), anHourAgo()))
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    protected long gameRevision(HttpGraphQlTester tester, String gameId) {
        return tester.document("query { game(id: %s) { revision } }".formatted(gameId))
                .execute()
                .path("game.revision")
                .entity(Long.class)
                .get();
    }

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

    protected void makeMutualFollows(HttpGraphQlTester user1, HttpGraphQlTester user2) {
        makeMutualFollows(user1, getCurrentUserId(user1), user2, getCurrentUserId(user2));
    }

    protected void makeMutualFollows(HttpGraphQlTester user1, Long user1Id, HttpGraphQlTester user2, Long user2Id) {
        followUser(user1, user2Id);
        followUser(user2, user1Id);
    }

    protected HttpGraphQlTester authenticatedTester(String userId, String username) {
        return authenticatedTester(userId, username, username + "@test.example.com", false, "Test", "User");
    }

    protected HttpGraphQlTester authenticatedTester(
            String userId, String username, String email, boolean emailVerified, String firstName, String lastName) {
        return withAccount(
                userId,
                buildTestJwt(userId, username, email, emailVerified, firstName, lastName, Duration.ofSeconds(3600)));
    }

    protected HttpGraphQlTester testerWithoutAccount(String userId) {
        return testerWithoutAccount(userId, userId);
    }

    protected HttpGraphQlTester testerWithoutAccount(String userId, String username) {
        return withToken(userId, buildTestJwt(userId, username, Duration.ofSeconds(3600)));
    }

    private HttpGraphQlTester withAccount(String userId, Jwt jwt) {
        HttpGraphQlTester tester = withToken(userId, jwt);
        if (!hasAccount(userId)) {
            openAccount(tester);
        }
        return tester;
    }

    private HttpGraphQlTester withToken(String userId, Jwt jwt) {
        String token = TOKEN_PREFIX + userId;
        when(jwtDecoder.decode(token)).thenReturn(jwt);
        return graphQlTester.mutate().header("Authorization", "Bearer " + token).build();
    }

    private boolean hasAccount(String keycloakSub) {
        return accounts.queryForObject(
                "select exists (select 1 from playground_user where keycloak_sub = ?)", Boolean.class, keycloakSub);
    }

    protected void openAccount(HttpGraphQlTester tester) {
        tester.document("""
                        mutation {
                          openAccount(input: { birthDate: "%s" }) {
                            ... on OpenAccountResponse { account { state } }
                          }
                        }
                        """.formatted(TestConstants.BIRTH_DATE))
                .execute()
                .path("openAccount.account.state")
                .entity(String.class)
                .isEqualTo("ACTIVE");
    }

    protected HttpGraphQlTester authenticatedTesterWithRoles(String userId, Map<String, List<String>> rolesByClient) {
        Map<String, Object> resourceAccess = new HashMap<>();
        rolesByClient.forEach((clientId, roles) -> resourceAccess.put(clientId, Map.of("roles", roles)));
        return withAccount(
                userId,
                Jwt.withTokenValue(TOKEN_PREFIX + userId)
                        .headers(headers -> headers.put("alg", "none"))
                        .claims(claims -> claims.putAll(buildTestJwt(userId, userId, Duration.ofSeconds(3600))
                                .getClaims()))
                        .claim("resource_access", resourceAccess)
                        .build());
    }

    protected HttpGraphQlTester authenticatedTesterWithoutRoles(String userId) {
        return withAccount(
                userId,
                Jwt.withTokenValue(TOKEN_PREFIX + userId)
                        .header("alg", "none")
                        .subject(userId)
                        .claim("preferred_username", userId)
                        .claim("email", userId + "@test.example.com")
                        .claim("given_name", "Test")
                        .claim("family_name", "User")
                        .issuedAt(Instant.now())
                        .expiresAt(Instant.now().plusSeconds(3600))
                        .build());
    }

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

    protected WebSocketGraphQlTester authenticatedWsTester(String userId) {
        return authenticatedWsTester(userId, userId);
    }

    protected WebSocketGraphQlTester authenticatedWsTester(String userId, String username) {
        return authenticatedWsTester(userId, username, username + "@test.example.com", false);
    }

    protected WebSocketGraphQlTester authenticatedWsTester(
            String userId, String username, String email, boolean emailVerified) {
        withAccount(userId, buildTestJwt(userId, username, email, emailVerified, Duration.ofSeconds(3600)));
        return buildAndStartWsTester(TOKEN_PREFIX + userId);
    }

    protected WebSocketGraphQlTester shortLivedWsTester(String userId, Duration tokenValidity) {
        withAccount(userId, buildTestJwt(userId, userId, tokenValidity));
        return buildAndStartWsTester(TOKEN_PREFIX + userId);
    }

    protected WebSocketGraphQlTester unauthenticatedWsTester() {
        return buildAndStartWsTester(null);
    }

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

    protected static void assertRefusedError(GraphQlTester.Response response) {
        response.path("*.__typename").entityList(String.class).containsExactly("RefusedError");
    }

    protected static Map<String, Object> extensionsWithoutReference(Map<String, Object> extensions) {
        Map<String, Object> rest = new HashMap<>(extensions);
        rest.remove("reference");
        return rest;
    }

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
        return buildTestJwt(userId, username, email, emailVerified, "Test", "User", validity);
    }

    private static Jwt buildTestJwt(
            String userId,
            String username,
            String email,
            boolean emailVerified,
            String firstName,
            String lastName,
            Duration validity) {
        Instant now = Instant.now();
        return Jwt.withTokenValue(TOKEN_PREFIX + userId)
                .header("alg", "none")
                .subject(userId)
                .claim("preferred_username", username)
                .claim("email", email)
                .claim("email_verified", emailVerified)
                .claim("given_name", firstName)
                .claim("family_name", lastName)
                .claim("resource_access", Map.of(CLIENT_ID, Map.of("roles", List.of("user"))))
                .issuedAt(now)
                .expiresAt(now.plus(validity))
                .build();
    }
}
