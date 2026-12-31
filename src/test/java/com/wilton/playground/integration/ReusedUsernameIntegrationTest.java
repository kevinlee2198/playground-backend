package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.user.service.PlaygroundUserService;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.PlatformTransactionManager;

class ReusedUsernameIntegrationTest extends AbstractIntegrationTest {

    private static final String NAME = "reused_name";
    private static final String EARLIER = "reused-earlier";
    private static final String NEWCOMER = "reused-newcomer";

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private PlaygroundUserService playgroundUserService;

    private Long earlierId;
    private String earlierGameId;

    @BeforeEach
    void setUp() {
        HttpGraphQlTester earlier = authenticatedTester(EARLIER, NAME);
        earlierId = getCurrentUserId(earlier);
        earlierGameId = createPublicBasketballGameAndGetId(earlier);
    }

    @Test
    void newPersonWithANameARemovedAccountUsed_isAnsweredAsThemselves_andTheOldAccountKeepsItsHistory() {
        HttpGraphQlTester newcomer = authenticatedTester(NEWCOMER, NAME);

        Map<String, String> person = me(newcomer);

        assertThat(person.get("id")).isNotEqualTo(earlierId.toString());
        assertThat(person.get("username")).isEqualTo(NAME);
        assertThat(userNamed(newcomer, NAME)).isEqualTo(person);
        assertThat(ownerOfTheEarlierGame(newcomer)).isEqualTo(earlierWithoutTheName());
    }

    @Test
    void renamedPersonWhoseOldNameIsInUse_getsTheirNewNameWhenTheyReturn() {
        HttpGraphQlTester renamed = authenticatedTester(EARLIER, "reused_renamed");
        HttpGraphQlTester newcomer = authenticatedTester(NEWCOMER, NAME);
        Map<String, String> person = me(newcomer);

        assertThat(me(renamed)).isEqualTo(profile(earlierId, "reused_renamed", NAME));
        assertThat(me(newcomer)).isEqualTo(person);
    }

    @Test
    void tokenFromBeforeTheRename_doesNotTakeTheNameBack() {
        HttpGraphQlTester earlier = authenticatedTester(EARLIER, NAME);
        HttpGraphQlTester newcomer = authenticatedTester(NEWCOMER, NAME);
        Map<String, String> person = me(newcomer);

        assertThat(me(earlier)).isEqualTo(earlierWithoutTheName());
        assertThat(me(newcomer)).isEqualTo(person);
    }

    @Test
    void earlierHolderStoringTheirProfileMeanwhile_doesNotShareTheName() throws Exception {
        HttpGraphQlTester earlier =
                authenticatedTester(EARLIER, NAME, NAME + "@test.example.com", false, "Changed", "User");

        try (ExecutorService requests = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<Long> answer;
            try (GameRowLockGate creation =
                    GameRowLockGate.holding(transactionManager, jdbcTemplate, "new account", this::createNewcomer)) {
                creation.hold();
                answer = requests.submit(() -> getCurrentUserId(earlier));
                creation.awaitWaiterOn("update playground_user");
            }
            assertThat(answer.get(10, TimeUnit.SECONDS)).isEqualTo(earlierId);
        }

        assertThat(jdbcTemplate.queryForList("select username from playground_user order by id", String.class))
                .isEqualTo(List.of(placeholder(), NAME));
    }

    private void createNewcomer() {
        playgroundUserService.openAccount(
                Jwt.withTokenValue("token")
                        .header("alg", "none")
                        .subject(NEWCOMER)
                        .claim("preferred_username", NAME)
                        .issuedAt(Instant.now())
                        .build(),
                TestConstants.BIRTH_DATE);
        entityManager.flush();
    }

    private Map<String, String> earlierWithoutTheName() {
        return profile(earlierId, placeholder(), NAME);
    }

    private String placeholder() {
        String username = jdbcTemplate.queryForObject(
                "select username from playground_user where id = ?", String.class, earlierId);
        assertThat(username).startsWith("former-");
        return username;
    }

    private Map<String, String> ownerOfTheEarlierGame(HttpGraphQlTester viewer) {
        return person(
                viewer,
                "game(id: %s) { members(first: 5) { edges { node { user { id username displayName } } } } }"
                        .formatted(earlierGameId),
                "game.members.edges[0].node.user");
    }

    private static Map<String, String> userNamed(HttpGraphQlTester viewer, String username) {
        return person(
                viewer, "user(input: { username: \"%s\" }) { id username displayName }".formatted(username), "user");
    }

    private static Map<String, String> me(HttpGraphQlTester tester) {
        return person(tester, "me { id username displayName }", "me");
    }

    private static Map<String, String> person(HttpGraphQlTester tester, String field, String path) {
        return tester.document("query { %s }".formatted(field))
                .execute()
                .path(path)
                .entity(new ParameterizedTypeReference<Map<String, String>>() {})
                .get();
    }

    private static Map<String, String> profile(Long id, String username, String displayName) {
        return Map.of("id", id.toString(), "username", username, "displayName", displayName);
    }
}
