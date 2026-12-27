package com.wilton.playground.integration;

import static com.wilton.playground.integration.StatsMutation.FOOTBALL_DEFENSIVE;
import static com.wilton.playground.integration.StatsTestClient.row;
import static com.wilton.playground.integration.StatsTestClient.save;

import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class FootballDefensiveStatsIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private String createFootballFlagGameAndGetId(HttpGraphQlTester tester) {
        return tester.document("""
                        mutation {
                          createGame(input: { football: {
                            requestId: "%s",
                            localStart: "2026-04-01T18:00", timeZone: "UTC",
                            description: "Flag football game",
                            metadata: { format: FLAG_FOOTBALL }
                          }}) {
                            ... on CreateGameResponse {
                              game { id }
                            }
                          }
                        }
                        """.formatted(UUID.randomUUID()))
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    private String addTeamInstanceAndGetId(HttpGraphQlTester tester, String gameId, String name) {
        return tester.document("""
                        mutation {
                          addGameParticipant(input: { teamInstance: {
                            requestId: "%s",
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
                        """.formatted(UUID.randomUUID(), gameId, name))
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
                    .path("saveFootballDefensiveStats.__typename")
                    .entity(String.class)
                    .isEqualTo("SaveFootballDefensiveStatsResponse")
                    .path("saveFootballDefensiveStats.stats[0].soloTackles")
                    .entity(Integer.class)
                    .isEqualTo(6)
                    .path("saveFootballDefensiveStats.stats[0].assistedTackles")
                    .entity(Integer.class)
                    .isEqualTo(3)
                    .path("saveFootballDefensiveStats.stats[0].sacks")
                    .entity(Integer.class)
                    .isEqualTo(2)
                    .path("saveFootballDefensiveStats.stats[0].tacklesForLoss")
                    .entity(Integer.class)
                    .isEqualTo(4)
                    .path("saveFootballDefensiveStats.stats[0].interceptions")
                    .entity(Integer.class)
                    .isEqualTo(1)
                    .path("saveFootballDefensiveStats.stats[0].interceptionReturnYards")
                    .entity(Integer.class)
                    .isEqualTo(18);
        }
    }
}
