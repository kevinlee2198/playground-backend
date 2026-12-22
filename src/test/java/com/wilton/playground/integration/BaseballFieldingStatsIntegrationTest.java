package com.wilton.playground.integration;

import static com.wilton.playground.integration.StatsMutation.BASEBALL_FIELDING;
import static com.wilton.playground.integration.StatsTestClient.assertInputRefused;
import static com.wilton.playground.integration.StatsTestClient.row;
import static com.wilton.playground.integration.StatsTestClient.save;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class BaseballFieldingStatsIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private String createBaseballGameAndGetId(HttpGraphQlTester tester) {
        return tester.document("""
                        mutation {
                          createGame(input: { baseball: {
                            startDate: "2026-04-01T18:00:00Z",
                            description: "Pickup baseball game",
                            metadata: { innings: 9 }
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

    private String addTeamInstanceAndGetId(HttpGraphQlTester tester, String gameId, String name) {
        return tester.document("""
                        mutation {
                          addGameParticipant(input: { teamInstance: {
                            gameId: %s,
                            name: "%s"
                          }}) {
                            ... on AddGameParticipantResponse {
                              participant {
                                ... on TeamInstance { id }
                              }
                            }
                          }
                        }
                        """.formatted(gameId, name))
                .execute()
                .path("addGameParticipant.participant.id")
                .entity(String.class)
                .get();
    }

    private void addUserToTeamInstance(HttpGraphQlTester tester, String teamInstanceId, String userId) {
        tester.document("""
                        mutation {
                          addUserToTeamInstance(input: {
                            teamInstanceId: %s,
                            userId: %s
                          }) {
                            ... on AddUserToTeamInstanceResponse {
                              teamInstance { id }
                            }
                          }
                        }
                        """.formatted(teamInstanceId, userId))
                .execute()
                .path("addUserToTeamInstance.teamInstance.id")
                .hasValue();
    }

    private void startGame(HttpGraphQlTester tester, String gameId) {
        tester.document("""
                        mutation {
                          startGame(input: { id: %s }) {
                            ... on StartGameResponse {
                              game { id gameStatus }
                            }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("startGame.game.gameStatus")
                .entity(String.class)
                .isEqualTo("IN_PROGRESS");
    }

    @Test
    void byGameId_withToken() {
        Account logger = account("bb-field-link-logger");
        Account stranger = account("bb-field-link-stranger");
        String gameId =
                loggedPublic(logger, "{ baseball: { innings: 9 } }", named("Cubs", me()), named("Sox", guest("Ann")));
        saveOwnStats(logger, BASEBALL_FIELDING, gameId, "putouts: 3");

        assertStatsReadableOnlyWithToken(logger, stranger, "baseballFieldingStats", gameId);
    }

    @Nested
    class SaveBaseballFieldingStats {

        private static final String USER_ID = "integ-bb-fielding-save";

        @Test
        void owner_canSaveFieldingStats_whenUserIsParticipant() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            String userId = getCurrentUserId(tester).toString();
            String gameId = createBaseballGameAndGetId(tester);
            String teamId = addTeamInstanceAndGetId(tester, gameId, "Home Team");
            addUserToTeamInstance(tester, teamId, userId);
            startGame(tester, gameId);

            save(
                            tester,
                            BASEBALL_FIELDING,
                            gameId,
                            "id putouts assists errors fieldingPercentage",
                            row(userId, "putouts: 8, assists: 3, errors: 1"))
                    .path("saveBaseballFieldingStatsBulk.__typename")
                    .entity(String.class)
                    .isEqualTo("SaveBaseballFieldingStatsBulkResponse")
                    .path("saveBaseballFieldingStatsBulk.fieldingStats[0].putouts")
                    .entity(Integer.class)
                    .isEqualTo(8)
                    .path("saveBaseballFieldingStatsBulk.fieldingStats[0].assists")
                    .entity(Integer.class)
                    .isEqualTo(3)
                    .path("saveBaseballFieldingStatsBulk.fieldingStats[0].errors")
                    .entity(Integer.class)
                    .isEqualTo(1);
        }

        @Test
        void saveFieldingStats_withoutParticipant_failsWithError() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-no-participant");

            String userId = getCurrentUserId(tester).toString();
            String gameId = createBaseballGameAndGetId(tester);
            startGame(tester, gameId);

            assertInputRefused(
                    save(tester, BASEBALL_FIELDING, gameId, "id", row(userId, "putouts: 5")),
                    BASEBALL_FIELDING,
                    "PLAYER_NOT_IN_GAME",
                    "fieldingStats[0].userId");
        }

        @Test
        void saveFieldingStats_wrongSportType_returnsInvalidSportTypeError() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-wrong-sport");

            String userId = getCurrentUserId(tester).toString();
            String gameId = createTennisSinglesGameAndGetId(tester);

            save(tester, BASEBALL_FIELDING, gameId, "id", row(userId, "putouts: 5"))
                    .path("saveBaseballFieldingStatsBulk.__typename")
                    .entity(String.class)
                    .isEqualTo("InvalidSportTypeError");
        }
    }
}
