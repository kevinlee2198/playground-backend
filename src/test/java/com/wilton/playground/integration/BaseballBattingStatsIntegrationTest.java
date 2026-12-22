package com.wilton.playground.integration;

import static com.wilton.playground.integration.StatsMutation.BASEBALL_BATTING;
import static com.wilton.playground.integration.StatsTestClient.assertInputRefused;
import static com.wilton.playground.integration.StatsTestClient.row;
import static com.wilton.playground.integration.StatsTestClient.save;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class BaseballBattingStatsIntegrationTest extends AbstractGameRecordingIntegrationTest {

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
        Account logger = account("bb-bat-link-logger");
        Account stranger = account("bb-bat-link-stranger");
        String gameId =
                loggedPublic(logger, "{ baseball: { innings: 9 } }", named("Cubs", me()), named("Sox", guest("Ann")));
        saveOwnStats(logger, BASEBALL_BATTING, gameId, "hits: 2");

        assertStatsReadableOnlyWithToken(logger, stranger, "baseballBattingStats", gameId);
    }

    @Nested
    class SaveBaseballBattingStats {

        private static final String USER_ID = "integ-bb-batting-save";

        @Test
        void owner_canSaveBattingStats_whenUserIsParticipant() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            String userId = getCurrentUserId(tester).toString();
            String gameId = createBaseballGameAndGetId(tester);
            String teamId = addTeamInstanceAndGetId(tester, gameId, "Home Team");
            addUserToTeamInstance(tester, teamId, userId);
            startGame(tester, gameId);

            save(tester, BASEBALL_BATTING, gameId, "id atBats runs hits homeRuns rbi battingAverage", row(userId, """
                                    atBats: 4,
                                    runs: 1,
                                    hits: 2,
                                    doubles: 1,
                                    triples: 0,
                                    homeRuns: 1,
                                    rbi: 3,
                                    walks: 1,
                                    strikeouts: 1,
                                    stolenBases: 1,
                                    caughtStealing: 0,
                                    hitByPitch: 0,
                                    sacrifices: 0
                                    """))
                    .path("saveBaseballBattingStatsBulk.__typename")
                    .entity(String.class)
                    .isEqualTo("SaveBaseballBattingStatsBulkResponse")
                    .path("saveBaseballBattingStatsBulk.battingStats[0].atBats")
                    .entity(Integer.class)
                    .isEqualTo(4)
                    .path("saveBaseballBattingStatsBulk.battingStats[0].hits")
                    .entity(Integer.class)
                    .isEqualTo(2)
                    .path("saveBaseballBattingStatsBulk.battingStats[0].homeRuns")
                    .entity(Integer.class)
                    .isEqualTo(1)
                    .path("saveBaseballBattingStatsBulk.battingStats[0].rbi")
                    .entity(Integer.class)
                    .isEqualTo(3);
        }

        @Test
        void saveBattingStats_withoutParticipant_failsWithError() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-no-participant");

            String userId = getCurrentUserId(tester).toString();
            String gameId = createBaseballGameAndGetId(tester);
            startGame(tester, gameId);

            assertInputRefused(
                    save(tester, BASEBALL_BATTING, gameId, "id", row(userId, "hits: 2")),
                    BASEBALL_BATTING,
                    "PLAYER_NOT_IN_GAME",
                    "battingStats[0].userId");
        }

        @Test
        void saveBattingStats_wrongSportType_returnsInvalidSportTypeError() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-wrong-sport");

            String userId = getCurrentUserId(tester).toString();
            String gameId = createTennisSinglesGameAndGetId(tester);

            save(tester, BASEBALL_BATTING, gameId, "id", row(userId, "hits: 2"))
                    .path("saveBaseballBattingStatsBulk.__typename")
                    .entity(String.class)
                    .isEqualTo("InvalidSportTypeError");
        }
    }
}
