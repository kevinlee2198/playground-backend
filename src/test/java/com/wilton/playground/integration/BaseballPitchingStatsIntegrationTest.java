package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class BaseballPitchingStatsIntegrationTest extends AbstractGameRecordingIntegrationTest {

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
        Account logger = account("bb-pitch-link-logger");
        Account stranger = account("bb-pitch-link-stranger");
        String gameId =
                loggedPublic(logger, "{ baseball: { innings: 9 } }", named("Cubs", me()), named("Sox", guest("Ann")));
        saveOwnStats(logger, "saveBaseballPitchingStats", gameId, "hitsAllowed: 2");

        assertThat(statGameIds(stranger.tester(), "baseballPitchingStats", List.of(gameId), null, null))
                .isEmpty();
        assertThat(statGameIds(
                        stranger.tester(),
                        "baseballPitchingStats",
                        List.of(gameId),
                        null,
                        List.of(tokenOf(logger, gameId))))
                .containsExactly(gameId);
    }

    @Nested
    class SaveBaseballPitchingStats {

        private static final String USER_ID = "integ-bb-pitching-save";

        @Test
        void owner_canSavePitchingStats_whenUserIsParticipant() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            String userId = getCurrentUserId(tester).toString();
            String gameId = createBaseballGameAndGetId(tester);
            String teamId = addTeamInstanceAndGetId(tester, gameId, "Home Team");
            addUserToTeamInstance(tester, teamId, userId);
            startGame(tester, gameId);

            tester.document("""
                            mutation {
                              saveBaseballPitchingStats(input: {
                                userId: %s,
                                gameId: %s,
                                inningsPitched: 6.1,
                                hitsAllowed: 5,
                                runsAllowed: 2,
                                earnedRuns: 2,
                                walks: 1,
                                strikeouts: 8,
                                homeRunsAllowed: 0,
                                hitBatsmen: 1,
                                wildPitches: 0,
                                pitchCount: 95,
                                win: true,
                                loss: false,
                                creditedSave: false
                              }) {
                                __typename
                                ... on SaveBaseballPitchingStatsResponse {
                                  baseballPitchingStats {
                                    id
                                    inningsPitched
                                    hitsAllowed
                                    strikeouts
                                    win
                                    loss
                                    creditedSave
                                    era
                                  }
                                }
                              }
                            }
                            """.formatted(userId, gameId))
                    .execute()
                    .path("saveBaseballPitchingStats.__typename")
                    .entity(String.class)
                    .isEqualTo("SaveBaseballPitchingStatsResponse")
                    .path("saveBaseballPitchingStats.baseballPitchingStats.inningsPitched")
                    .entity(Float.class)
                    .isEqualTo(6.1f)
                    .path("saveBaseballPitchingStats.baseballPitchingStats.hitsAllowed")
                    .entity(Integer.class)
                    .isEqualTo(5)
                    .path("saveBaseballPitchingStats.baseballPitchingStats.strikeouts")
                    .entity(Integer.class)
                    .isEqualTo(8)
                    .path("saveBaseballPitchingStats.baseballPitchingStats.win")
                    .entity(Boolean.class)
                    .isEqualTo(true)
                    .path("saveBaseballPitchingStats.baseballPitchingStats.loss")
                    .entity(Boolean.class)
                    .isEqualTo(false)
                    .path("saveBaseballPitchingStats.baseballPitchingStats.creditedSave")
                    .entity(Boolean.class)
                    .isEqualTo(false);
        }

        @Test
        void savePitchingStats_withoutParticipant_failsWithError() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-no-participant");

            String userId = getCurrentUserId(tester).toString();
            String gameId = createBaseballGameAndGetId(tester);
            startGame(tester, gameId);

            tester.document("""
                            mutation {
                              saveBaseballPitchingStats(input: {
                                userId: %s,
                                gameId: %s,
                                strikeouts: 5
                              }) {
                                ... on SaveBaseballPitchingStatsResponse {
                                  baseballPitchingStats { id }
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
        void savePitchingStats_wrongSportType_returnsInvalidSportTypeError() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-wrong-sport");

            String userId = getCurrentUserId(tester).toString();
            String gameId = createTennisSinglesGameAndGetId(tester);

            tester.document("""
                            mutation {
                              saveBaseballPitchingStats(input: {
                                userId: %s,
                                gameId: %s,
                                strikeouts: 5
                              }) {
                                __typename
                                ... on InvalidSportTypeError {
                                  message
                                }
                              }
                            }
                            """.formatted(userId, gameId))
                    .execute()
                    .path("saveBaseballPitchingStats.__typename")
                    .entity(String.class)
                    .isEqualTo("InvalidSportTypeError");
        }
    }
}
