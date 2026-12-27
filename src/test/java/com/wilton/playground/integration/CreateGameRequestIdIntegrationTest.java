package com.wilton.playground.integration;

import static com.wilton.playground.integration.ArchiveRaceSupport.GAME_INSERT;
import static com.wilton.playground.integration.ArchiveRaceSupport.WAITER_SECONDS;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.GraphQlResponse;
import org.springframework.graphql.execution.ErrorType;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

class CreateGameRequestIdIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void theSameRequestIdTwice_returnsTheFirstGame() {
        HttpGraphQlTester tester = authenticatedTester("create-request-twice");
        UUID requestId = UUID.randomUUID();

        String first = createdGameId(tester, requestId, "First");
        String second = createdGameId(tester, requestId, "Second");

        assertThat(second).isEqualTo(first);
        assertThat(jdbcTemplate.queryForList("select description from game", String.class))
                .containsExactly("First");
        assertThat(jdbcTemplate.queryForList(
                        "select user_id from game_member where game_id = ? and role = 'OWNER'",
                        Long.class,
                        Long.valueOf(first)))
                .containsExactly(getCurrentUserId(tester));
    }

    @Test
    void theSameRequestIdFromAnotherPerson_createsTheirOwnGame() {
        UUID requestId = UUID.randomUUID();

        String mine = createdGameId(authenticatedTester("create-request-me"), requestId, "Mine");
        String theirs = createdGameId(authenticatedTester("create-request-other"), requestId, "Theirs");

        assertThat(theirs).isNotEqualTo(mine);
        assertThat(gameIds()).containsExactlyInAnyOrder(mine, theirs);
    }

    @Test
    void theSameRequestIdOfAGameNowHidden_isAnsweredLikeAnyHiddenGame() {
        HttpGraphQlTester creator = authenticatedTester("create-request-creator");
        HttpGraphQlTester newOwner = authenticatedTester("create-request-new-owner");
        Long creatorId = getCurrentUserId(creator);
        Long newOwnerId = getCurrentUserId(newOwner);
        UUID requestId = UUID.randomUUID();
        String gameId = createdGameId(creator, requestId, "Mine");
        change(creator, "updateGame", "id: %s, visibility: PRIVATE".formatted(gameId));
        change(creator, "transferGameOwnership", "gameId: %s, userId: %d".formatted(gameId, newOwnerId));
        change(newOwner, "removeGameEditor", "gameId: %s, userId: %d".formatted(gameId, creatorId));
        change(newOwner, "updateGame", "id: %s, description: \"Not yours\"".formatted(gameId));

        create(creator, requestId, "Mine")
                .path("createGame")
                .entity(Object.class)
                .isEqualTo(Map.of("__typename", "RefusedError"));
        assertThat(gameIds()).containsExactly(gameId);
    }

    @ParameterizedTest
    @CsvSource({
        "baseball, innings: 9",
        "basketball, format: FIVE_ON_FIVE",
        "football, format: FLAG_FOOTBALL",
        "tennis, format: SINGLES",
        "pickleball, format: SINGLES",
        "volleyball, format: INDOOR"
    })
    void anEmptyRequestId_isBadInput_andNothingIsCreated(String sport, String metadata) {
        GraphQlResponse answer = authenticatedTester("create-request-empty")
                .document("""
                                mutation {
                                  createGame(input: { %s: {
                                    requestId: "", localStart: "2026-04-01T18:00", timeZone: "UTC", metadata: { %s }
                                  } }) { __typename }
                                }
                                """.formatted(sport, metadata))
                .execute()
                .returnResponse();

        assertThat(answer.getErrors()).hasSize(1);
        assertThat(answer.getErrors().getFirst().getErrorType()).isEqualTo(ErrorType.BAD_REQUEST);
        assertThat(gameIds()).isEmpty();
    }

    @Test
    void twoAtOnce_createOneGame() throws Exception {
        HttpGraphQlTester tester = authenticatedTester("create-request-at-once");
        provisionUser(tester);
        UUID requestId = UUID.randomUUID();

        List<String> answers;
        try (ExecutorService pool = Executors.newFixedThreadPool(2);
                GameRowLockGate gate = GameRowLockGate.holding(
                        transactionManager,
                        jdbcTemplate,
                        "Game inserts",
                        () -> jdbcTemplate.execute("lock table game in share row exclusive mode"))) {
            gate.hold();
            Future<String> first = pool.submit(
                    () -> gameIdOrNull(create(tester, requestId, "First").returnResponse()));
            Future<String> second = pool.submit(
                    () -> gameIdOrNull(create(tester, requestId, "Second").returnResponse()));
            gate.awaitWaitersOn(GAME_INSERT, 2);
            gate.release();
            answers = Stream.of(
                            first.get(WAITER_SECONDS, TimeUnit.SECONDS), second.get(WAITER_SECONDS, TimeUnit.SECONDS))
                    .filter(Objects::nonNull)
                    .distinct()
                    .toList();
        }

        assertThat(gameIds()).hasSize(1).isEqualTo(answers);
    }

    private static void change(HttpGraphQlTester caller, String mutation, String input) {
        caller.document("mutation { %s(input: { %s }) { __typename } }".formatted(mutation, input))
                .execute()
                .path(mutation + ".__typename")
                .entity(String.class)
                .isEqualTo(mutation.substring(0, 1).toUpperCase(Locale.ROOT) + mutation.substring(1) + "Response");
    }

    private List<String> gameIds() {
        return jdbcTemplate.queryForList("select id::text from game", String.class);
    }

    private static String createdGameId(HttpGraphQlTester tester, UUID requestId, String description) {
        return create(tester, requestId, description)
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    private static String gameIdOrNull(GraphQlResponse response) {
        return response.field("createGame.game.id").getValue();
    }

    private static GraphQlTester.Response create(HttpGraphQlTester tester, UUID requestId, String description) {
        return tester.document("""
                        mutation {
                          createGame(input: { basketball: {
                            requestId: "%s"
                            localStart: "2026-04-01T18:00", timeZone: "UTC"
                            description: "%s"
                            metadata: { format: FIVE_ON_FIVE }
                          } }) {
                            __typename
                            ... on CreateGameResponse { game { id } }
                          }
                        }
                        """.formatted(requestId, description)).execute();
    }
}
