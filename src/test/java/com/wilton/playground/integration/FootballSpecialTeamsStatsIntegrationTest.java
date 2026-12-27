package com.wilton.playground.integration;

import static com.wilton.playground.integration.StatsMutation.FOOTBALL_SPECIAL_TEAMS;
import static com.wilton.playground.integration.StatsTestClient.row;
import static com.wilton.playground.integration.StatsTestClient.save;

import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class FootballSpecialTeamsStatsIntegrationTest extends AbstractGameRecordingIntegrationTest {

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
        Account logger = account("fb-st-link-logger");
        Account stranger = account("fb-st-link-stranger");
        String gameId = loggedPublic(
                logger, "{ football: { format: FLAG_FOOTBALL } }", named("Hawks", me()), named("Owls", guest("Ann")));
        saveOwnStats(logger, FOOTBALL_SPECIAL_TEAMS, gameId, "fieldGoalsMade: 1");

        assertStatsReadableOnlyWithToken(logger, stranger, "footballSpecialTeamsStats", gameId);
    }

    @Nested
    class SaveFootballSpecialTeamsStats {

        private static final String USER_ID = "integ-fb-st-save";

        @Test
        void owner_canSaveSpecialTeamsStats_whenUserIsParticipant() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            String userId = getCurrentUserId(tester).toString();
            String gameId = createFootballFlagGameAndGetId(tester);
            String teamId = addTeamInstanceAndGetId(tester, gameId, "Team A");
            addUserToTeamInstance(tester, teamId, userId);
            startGame(tester, gameId);

            save(tester, FOOTBALL_SPECIAL_TEAMS, gameId, """
                            id
                            fieldGoalsMade
                            fieldGoalsAttempted
                            longestFieldGoal
                            extraPointsMade
                            extraPointsAttempted
                            punts
                            puntYards
                            """, row(userId, """
                                    fieldGoalsMade: 3,
                                    fieldGoalsAttempted: 4,
                                    longestFieldGoal: 52,
                                    extraPointsMade: 4,
                                    extraPointsAttempted: 4,
                                    punts: 5,
                                    puntYards: 220
                                    """))
                    .path("saveFootballSpecialTeamsStats.__typename")
                    .entity(String.class)
                    .isEqualTo("SaveFootballSpecialTeamsStatsResponse")
                    .path("saveFootballSpecialTeamsStats.stats[0].fieldGoalsMade")
                    .entity(Integer.class)
                    .isEqualTo(3)
                    .path("saveFootballSpecialTeamsStats.stats[0].fieldGoalsAttempted")
                    .entity(Integer.class)
                    .isEqualTo(4)
                    .path("saveFootballSpecialTeamsStats.stats[0].longestFieldGoal")
                    .entity(Integer.class)
                    .isEqualTo(52)
                    .path("saveFootballSpecialTeamsStats.stats[0].extraPointsMade")
                    .entity(Integer.class)
                    .isEqualTo(4)
                    .path("saveFootballSpecialTeamsStats.stats[0].punts")
                    .entity(Integer.class)
                    .isEqualTo(5)
                    .path("saveFootballSpecialTeamsStats.stats[0].puntYards")
                    .entity(Integer.class)
                    .isEqualTo(220);
        }
    }
}
