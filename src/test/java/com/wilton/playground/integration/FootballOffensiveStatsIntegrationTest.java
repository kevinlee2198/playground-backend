package com.wilton.playground.integration;

import static com.wilton.playground.integration.StatsMutation.FOOTBALL_OFFENSIVE;
import static com.wilton.playground.integration.StatsTestClient.row;
import static com.wilton.playground.integration.StatsTestClient.save;

import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class FootballOffensiveStatsIntegrationTest extends AbstractGameRecordingIntegrationTest {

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
        Account logger = account("fb-off-link-logger");
        Account stranger = account("fb-off-link-stranger");
        String gameId = loggedPublic(
                logger, "{ football: { format: FLAG_FOOTBALL } }", named("Hawks", me()), named("Owls", guest("Ann")));
        saveOwnStats(logger, FOOTBALL_OFFENSIVE, gameId, "completions: 3");

        assertStatsReadableOnlyWithToken(logger, stranger, "footballOffensiveStats", gameId);
    }

    @Nested
    class SaveFootballOffensiveStats {

        private static final String USER_ID = "integ-fb-off-save";

        @Test
        void owner_canSaveOffensiveStats_whenUserIsParticipant() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            String userId = getCurrentUserId(tester).toString();
            String gameId = createFootballFlagGameAndGetId(tester);
            String teamId = addTeamInstanceAndGetId(tester, gameId, "Team A");
            addUserToTeamInstance(tester, teamId, userId);
            startGame(tester, gameId);

            save(tester, FOOTBALL_OFFENSIVE, gameId, """
                            id
                            completions
                            passAttempts
                            passingYards
                            passingTouchdowns
                            rushingYards
                            receivingYards
                            """, row(userId, """
                                    completions: 22,
                                    passAttempts: 35,
                                    passingYards: 280,
                                    passingTouchdowns: 3,
                                    rushAttempts: 8,
                                    rushingYards: 45,
                                    rushingTouchdowns: 1,
                                    receptions: 6,
                                    receivingYards: 72
                                    """))
                    .path("saveFootballOffensiveStats.__typename")
                    .entity(String.class)
                    .isEqualTo("SaveFootballOffensiveStatsResponse")
                    .path("saveFootballOffensiveStats.stats[0].completions")
                    .entity(Integer.class)
                    .isEqualTo(22)
                    .path("saveFootballOffensiveStats.stats[0].passAttempts")
                    .entity(Integer.class)
                    .isEqualTo(35)
                    .path("saveFootballOffensiveStats.stats[0].passingYards")
                    .entity(Integer.class)
                    .isEqualTo(280)
                    .path("saveFootballOffensiveStats.stats[0].passingTouchdowns")
                    .entity(Integer.class)
                    .isEqualTo(3)
                    .path("saveFootballOffensiveStats.stats[0].rushingYards")
                    .entity(Integer.class)
                    .isEqualTo(45)
                    .path("saveFootballOffensiveStats.stats[0].receivingYards")
                    .entity(Integer.class)
                    .isEqualTo(72);
        }
    }
}
