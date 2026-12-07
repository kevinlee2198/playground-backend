package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class FootballOffensiveStatsIntegrationTest extends AbstractGameRecordingIntegrationTest {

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
        Account logger = account("fb-off-link-logger");
        Account stranger = account("fb-off-link-stranger");
        String gameId = loggedPublic(
                logger, "{ football: { format: FLAG_FOOTBALL } }", named("Hawks", me()), named("Owls", guest("Ann")));
        saveOwnStats(logger, "saveFootballOffensiveStats", gameId, "completions: 3");

        assertThat(statGameIds(stranger.tester(), "footballOffensiveStats", List.of(gameId), null, null))
                .isEmpty();
        assertThat(statGameIds(
                        stranger.tester(),
                        "footballOffensiveStats",
                        List.of(gameId),
                        null,
                        List.of(tokenOf(logger, gameId))))
                .containsExactly(gameId);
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

            tester.document("""
                            mutation {
                              saveFootballOffensiveStats(input: {
                                userId: %s,
                                gameId: %s,
                                completions: 22,
                                passAttempts: 35,
                                passingYards: 280,
                                passingTouchdowns: 3,
                                rushAttempts: 8,
                                rushingYards: 45,
                                rushingTouchdowns: 1,
                                receptions: 6,
                                receivingYards: 72
                              }) {
                                __typename
                                ... on SaveFootballOffensiveStatsResponse {
                                  footballOffensiveStats {
                                    id
                                    completions
                                    passAttempts
                                    passingYards
                                    passingTouchdowns
                                    rushingYards
                                    receivingYards
                                  }
                                }
                              }
                            }
                            """.formatted(userId, gameId))
                    .execute()
                    .path("saveFootballOffensiveStats.__typename")
                    .entity(String.class)
                    .isEqualTo("SaveFootballOffensiveStatsResponse")
                    .path("saveFootballOffensiveStats.footballOffensiveStats.completions")
                    .entity(Integer.class)
                    .isEqualTo(22)
                    .path("saveFootballOffensiveStats.footballOffensiveStats.passAttempts")
                    .entity(Integer.class)
                    .isEqualTo(35)
                    .path("saveFootballOffensiveStats.footballOffensiveStats.passingYards")
                    .entity(Integer.class)
                    .isEqualTo(280)
                    .path("saveFootballOffensiveStats.footballOffensiveStats.passingTouchdowns")
                    .entity(Integer.class)
                    .isEqualTo(3)
                    .path("saveFootballOffensiveStats.footballOffensiveStats.rushingYards")
                    .entity(Integer.class)
                    .isEqualTo(45)
                    .path("saveFootballOffensiveStats.footballOffensiveStats.receivingYards")
                    .entity(Integer.class)
                    .isEqualTo(72);
        }

        @Test
        void saveOffensiveStats_withoutParticipant_failsWithError() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-no-participant");

            String userId = getCurrentUserId(tester).toString();
            String gameId = createFootballFlagGameAndGetId(tester);
            startGame(tester, gameId);

            tester.document("""
                            mutation {
                              saveFootballOffensiveStats(input: {
                                userId: %s,
                                gameId: %s,
                                completions: 10
                              }) {
                                ... on SaveFootballOffensiveStatsResponse {
                                  footballOffensiveStats { id }
                                }
                              }
                            }
                            """.formatted(userId, gameId))
                    .execute()
                    .errors()
                    .expect(error -> "BAD_REQUEST".equals(error.getExtensions().get("classification")))
                    .verify();
        }

        @Test
        void saveOffensiveStats_wrongSportType_returnsInvalidSportTypeError() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-wrong-sport");

            String userId = getCurrentUserId(tester).toString();
            String gameId = createTennisSinglesGameAndGetId(tester);

            tester.document("""
                            mutation {
                              saveFootballOffensiveStats(input: {
                                userId: %s,
                                gameId: %s,
                                completions: 5
                              }) {
                                __typename
                                ... on InvalidSportTypeError {
                                  message
                                }
                              }
                            }
                            """.formatted(userId, gameId))
                    .execute()
                    .path("saveFootballOffensiveStats.__typename")
                    .entity(String.class)
                    .isEqualTo("InvalidSportTypeError");
        }
    }
}
