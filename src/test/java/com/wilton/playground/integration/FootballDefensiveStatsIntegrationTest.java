package com.wilton.playground.integration;

import static com.wilton.playground.integration.StatsMutation.FOOTBALL_DEFENSIVE;
import static com.wilton.playground.integration.StatsTestClient.assertInputRefused;
import static com.wilton.playground.integration.StatsTestClient.row;
import static com.wilton.playground.integration.StatsTestClient.save;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class FootballDefensiveStatsIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private String createFootballFlagGameAndGetId(HttpGraphQlTester tester) {
        return tester.document("""
                        mutation {
                          createGame(input: { football: {
                            startDate: "2026-04-01T18:00:00Z",
                            description: "Flag football game",
                            metadata: { format: FLAG_FOOTBALL }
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
        Account logger = account("fb-def-link-logger");
        Account stranger = account("fb-def-link-stranger");
        String gameId = loggedPublic(
                logger, "{ football: { format: FLAG_FOOTBALL } }", named("Hawks", me()), named("Owls", guest("Ann")));
        saveOwnStats(logger, FOOTBALL_DEFENSIVE, gameId, "soloTackles: 2");

        assertStatsReadableOnlyWithToken(logger, stranger, "footballDefensiveStats", gameId);
    }

    @Nested
    class SaveFootballDefensiveStats {

        private static final String USER_ID = "integ-fb-def-save";

        @Test
        void owner_canSaveDefensiveStats_whenUserIsParticipant() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            String userId = getCurrentUserId(tester).toString();
            String gameId = createFootballFlagGameAndGetId(tester);
            String teamId = addTeamInstanceAndGetId(tester, gameId, "Team A");
            addUserToTeamInstance(tester, teamId, userId);
            startGame(tester, gameId);

            save(tester, FOOTBALL_DEFENSIVE, gameId, """
                            id
                            soloTackles
                            assistedTackles
                            sacks
                            tacklesForLoss
                            interceptions
                            interceptionReturnYards
                            """, row(userId, """
                                    soloTackles: 6,
                                    assistedTackles: 3,
                                    sacks: 2,
                                    tacklesForLoss: 4,
                                    interceptions: 1,
                                    interceptionReturnYards: 18
                                    """))
                    .path("saveFootballDefensiveStatsBulk.__typename")
                    .entity(String.class)
                    .isEqualTo("SaveFootballDefensiveStatsBulkResponse")
                    .path("saveFootballDefensiveStatsBulk.defensiveStats[0].soloTackles")
                    .entity(Integer.class)
                    .isEqualTo(6)
                    .path("saveFootballDefensiveStatsBulk.defensiveStats[0].assistedTackles")
                    .entity(Integer.class)
                    .isEqualTo(3)
                    .path("saveFootballDefensiveStatsBulk.defensiveStats[0].sacks")
                    .entity(Integer.class)
                    .isEqualTo(2)
                    .path("saveFootballDefensiveStatsBulk.defensiveStats[0].tacklesForLoss")
                    .entity(Integer.class)
                    .isEqualTo(4)
                    .path("saveFootballDefensiveStatsBulk.defensiveStats[0].interceptions")
                    .entity(Integer.class)
                    .isEqualTo(1)
                    .path("saveFootballDefensiveStatsBulk.defensiveStats[0].interceptionReturnYards")
                    .entity(Integer.class)
                    .isEqualTo(18);
        }

        @Test
        void saveDefensiveStats_withoutParticipant_failsWithError() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-no-participant");

            String userId = getCurrentUserId(tester).toString();
            String gameId = createFootballFlagGameAndGetId(tester);
            startGame(tester, gameId);

            assertInputRefused(
                    save(tester, FOOTBALL_DEFENSIVE, gameId, "id", row(userId, "soloTackles: 3")),
                    FOOTBALL_DEFENSIVE,
                    "PLAYER_NOT_IN_GAME",
                    "defensiveStats[0].userId");
        }

        @Test
        void saveDefensiveStats_wrongSportType_returnsInvalidSportTypeError() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-wrong-sport");

            String userId = getCurrentUserId(tester).toString();
            String gameId = createTennisSinglesGameAndGetId(tester);

            save(tester, FOOTBALL_DEFENSIVE, gameId, "id", row(userId, "soloTackles: 3"))
                    .path("saveFootballDefensiveStatsBulk.__typename")
                    .entity(String.class)
                    .isEqualTo("InvalidSportTypeError");
        }
    }
}
