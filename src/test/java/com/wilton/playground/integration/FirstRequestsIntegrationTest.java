package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.user.service.PlaygroundUserService;
import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.PlatformTransactionManager;

class FirstRequestsIntegrationTest extends AbstractIntegrationTest {

    private static final String NEW_PERSON = "first-requests-new";

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private PlaygroundUserService playgroundUserService;

    @ParameterizedTest
    @ValueSource(ints = {1, 2})
    void moreRequestsWhileTheFirstCreatesTheAccount_areAnsweredAsThatPerson(int moreRequests) throws Exception {
        List<Future<Long>> answers = askWhileHeld(
                GameRowLockGate.holding(transactionManager, jdbcTemplate, "new account", this::createNewPerson),
                moreRequests);

        assertOneAccountAnsweredBy(answers);
    }

    @Test
    void requestsWhileACreationRollsBack_createTheAccountOnce() throws Exception {
        List<Future<Long>> answers = askWhileHeld(
                GameRowLockGate.holdingThenRollingBack(
                        transactionManager, jdbcTemplate, "new account", this::createNewPerson),
                2);

        assertOneAccountAnsweredBy(answers);
    }

    @Test
    void requestsWhileTheFirstCreatesTheAccount_leaveItOnePersonOfItsOwn() throws Exception {
        askWhileHeld(
                GameRowLockGate.holding(transactionManager, jdbcTemplate, "new account", this::createNewPerson), 2);

        assertOnePersonOfItsOwn();
    }

    @Test
    void requestsWhileACreationRollsBack_leaveTheAccountOnePersonOfItsOwn() throws Exception {
        askWhileHeld(
                GameRowLockGate.holdingThenRollingBack(
                        transactionManager, jdbcTemplate, "new account", this::createNewPerson),
                2);

        assertOnePersonOfItsOwn();
    }

    @Test
    void anotherNewPerson_doesNotWaitForTheFirst() throws Exception {
        try (GameRowLockGate gate =
                GameRowLockGate.holding(transactionManager, jdbcTemplate, "new account", this::createNewPerson)) {
            gate.hold();

            assertThat(getCurrentUserId(authenticatedTester("first-requests-other")))
                    .isEqualTo(accountId("first-requests-other"));
        }
    }

    private List<Future<Long>> askWhileHeld(GameRowLockGate creation, int requestCount) throws Exception {
        HttpGraphQlTester person = authenticatedTester(NEW_PERSON);
        try (ExecutorService requests = Executors.newVirtualThreadPerTaskExecutor();
                creation) {
            creation.hold();
            List<Future<Long>> answers = Stream.generate(() -> requests.submit(() -> getCurrentUserId(person)))
                    .limit(requestCount)
                    .toList();
            creation.awaitWaiters(requestCount);
            return answers;
        }
    }

    private void assertOneAccountAnsweredBy(List<Future<Long>> answers) {
        Long accountId = accountId(NEW_PERSON);
        assertThat(answers)
                .allSatisfy(answer ->
                        assertThat(answer).succeedsWithin(Duration.ZERO).isEqualTo(accountId));
        assertThat(jdbcTemplate.queryForList("select user_id from user_preferences", Long.class))
                .containsExactly(accountId);
    }

    private void assertOnePersonOfItsOwn() {
        assertThat(jdbcTemplate.queryForList("select user_id from person where source is null", Long.class))
                .containsExactly(accountId(NEW_PERSON));
    }

    private Long accountId(String keycloakSub) {
        return jdbcTemplate.queryForObject(
                "select id from playground_user where keycloak_sub = ?", Long.class, keycloakSub);
    }

    private void createNewPerson() {
        playgroundUserService.createUserIfMissing(Jwt.withTokenValue("token")
                .header("alg", "none")
                .subject(NEW_PERSON)
                .claim("preferred_username", NEW_PERSON)
                .issuedAt(Instant.now())
                .build());
        entityManager.flush();
    }
}
