package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class VolleyballIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private String createVolleyballIndoorGameAndGetId(HttpGraphQlTester tester) {
        return tester.document("""
                        mutation {
                          createGame(input: { volleyball: {
                            startDate: "2026-04-01T18:00:00Z",
                            description: "Indoor volleyball game",
                            metadata: {
                              format: INDOOR,
                              bestOf: 5,
                              pointsPerSet: 25,
                              pointsPerFinalSet: 15,
                              winByTwo: true
                            }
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

    private String createVolleyballBeachGameAndGetId(HttpGraphQlTester tester) {
        return tester.document("""
                        mutation {
                          createGame(input: { volleyball: {
                            startDate: "2026-05-01T10:00:00Z",
                            description: "Beach volleyball game",
                            metadata: {
                              format: BEACH,
                              bestOf: 3,
                              pointsPerSet: 21,
                              pointsPerFinalSet: 15,
                              winByTwo: true
                            }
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

    @Nested
    class CreateVolleyballGame {

        private static final String USER_ID = "integ-vb-create";

        @Test
        void createIndoorVolleyballGame_returnsGameWithMetadata() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            tester.document("""
                            mutation {
                              createGame(input: { volleyball: {
                                startDate: "2026-04-01T18:00:00Z",
                                description: "Indoor volleyball game",
                                metadata: {
                                  format: INDOOR,
                                  bestOf: 5,
                                  pointsPerSet: 25,
                                  pointsPerFinalSet: 15,
                                  winByTwo: true
                                }
                              }}) {
                                __typename
                                ... on CreateGameResponse {
                                  game {
                                    id
                                    sportType
                                    metadata {
                                      ... on VolleyballGameMetadata {
                                        format
                                        bestOf
                                        pointsPerSet
                                        pointsPerFinalSet
                                        winByTwo
                                      }
                                    }
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("createGame.__typename")
                    .entity(String.class)
                    .isEqualTo("CreateGameResponse")
                    .path("createGame.game.sportType")
                    .entity(String.class)
                    .isEqualTo("VOLLEYBALL")
                    .path("createGame.game.metadata.format")
                    .entity(String.class)
                    .isEqualTo("INDOOR")
                    .path("createGame.game.metadata.bestOf")
                    .entity(Integer.class)
                    .isEqualTo(5)
                    .path("createGame.game.metadata.pointsPerSet")
                    .entity(Integer.class)
                    .isEqualTo(25)
                    .path("createGame.game.metadata.pointsPerFinalSet")
                    .entity(Integer.class)
                    .isEqualTo(15)
                    .path("createGame.game.metadata.winByTwo")
                    .entity(Boolean.class)
                    .isEqualTo(true);
        }

        @Test
        void createBeachVolleyballGame_returnsGameWithMetadata() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-beach");

            tester.document("""
                            mutation {
                              createGame(input: { volleyball: {
                                startDate: "2026-05-01T10:00:00Z",
                                description: "Beach volleyball game",
                                metadata: {
                                  format: BEACH,
                                  bestOf: 3,
                                  pointsPerSet: 21,
                                  pointsPerFinalSet: 15,
                                  winByTwo: true
                                }
                              }}) {
                                __typename
                                ... on CreateGameResponse {
                                  game {
                                    id
                                    sportType
                                    metadata {
                                      ... on VolleyballGameMetadata {
                                        format
                                        bestOf
                                        pointsPerSet
                                        pointsPerFinalSet
                                        winByTwo
                                      }
                                    }
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("createGame.__typename")
                    .entity(String.class)
                    .isEqualTo("CreateGameResponse")
                    .path("createGame.game.sportType")
                    .entity(String.class)
                    .isEqualTo("VOLLEYBALL")
                    .path("createGame.game.metadata.format")
                    .entity(String.class)
                    .isEqualTo("BEACH")
                    .path("createGame.game.metadata.bestOf")
                    .entity(Integer.class)
                    .isEqualTo(3)
                    .path("createGame.game.metadata.pointsPerSet")
                    .entity(Integer.class)
                    .isEqualTo(21);
        }
    }

    @Nested
    class UpdateParticipantMetadata {

        private static final String USER_ID = "integ-vb-participant";

        @Test
        void updateTeamInstance_explicitNullName_isTopLevelBadRequestAndChangesNothing() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-null-name");
            String gameId = createVolleyballIndoorGameAndGetId(tester);
            String teamId = addTeamInstanceAndGetId(tester, gameId, "Team A");

            HttpGraphQlTester.Response response =
                    tester.document("""
                            mutation {
                              updateGameParticipant(input: { teamInstance: { id: %s, name: null }}) {
                                __typename
                                ... on UpdateGameParticipantResponse { participant { ... on TeamInstance { id } } }
                              }
                            }
                            """.formatted(teamId)).execute();

            response.errors()
                    .expect(error -> "BAD_REQUEST".equals(error.getExtensions().get("classification"))
                            && "This field cannot be cleared.".equals(error.getMessage()))
                    .verify();
            response.path("updateGameParticipant").pathDoesNotExist();

            tester.document("""
                            query { game(id: %s) { participants(first: 10) { edges { node { ... on TeamInstance { name } } } } } }
                            """.formatted(gameId))
                    .execute()
                    .path("game.participants.edges[0].node.name")
                    .entity(String.class)
                    .isEqualTo("Team A");
        }

        @Test
        void updateTeamInstanceWithVolleyballMetadata_setsScoreAndSets() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            String userId = getCurrentUserId(tester).toString();
            String gameId = createVolleyballIndoorGameAndGetId(tester);
            String teamId = addTeamInstanceAndGetId(tester, gameId, "Team A");
            addUserToTeamInstance(tester, teamId, userId);
            startGame(tester, gameId);

            tester.document("""
                            mutation {
                              updateGameParticipant(input: { teamInstance: {
                                id: %s,
                                metadata: { volleyball: {
                                  setsWon: 3,
                                  sets: [
                                    { pointsScored: 25 },
                                    { pointsScored: 22 },
                                    { pointsScored: 25 }
                                  ]
                                }}
                              }}) {
                                __typename
                                ... on UpdateGameParticipantResponse {
                                  participant {
                                    ... on TeamInstance {
                                      id
                                      metadata {
                                        ... on VolleyballParticipantMetadata {
                                          setsWon
                                          sets {
                                            pointsScored
                                          }
                                        }
                                      }
                                    }
                                  }
                                }
                              }
                            }
                            """.formatted(teamId))
                    .execute()
                    .path("updateGameParticipant.__typename")
                    .entity(String.class)
                    .isEqualTo("UpdateGameParticipantResponse")
                    .path("updateGameParticipant.participant.metadata.setsWon")
                    .entity(Integer.class)
                    .isEqualTo(3)
                    .path("updateGameParticipant.participant.metadata.sets[0].pointsScored")
                    .entity(Integer.class)
                    .isEqualTo(25)
                    .path("updateGameParticipant.participant.metadata.sets[1].pointsScored")
                    .entity(Integer.class)
                    .isEqualTo(22)
                    .path("updateGameParticipant.participant.metadata.sets[2].pointsScored")
                    .entity(Integer.class)
                    .isEqualTo(25);
        }
    }

    @Test
    void byGameId_withToken() {
        Account logger = account("vb-link-logger");
        Account stranger = account("vb-link-stranger");
        String gameId = loggedPublic(
                logger, "{ volleyball: { format: INDOOR } }", named("Spikers", me()), named("Diggers", guest("Ann")));
        saveOwnStats(logger, "saveVolleyballStats", gameId, "kills: 4");

        assertThat(statGameIds(stranger.tester(), "volleyballStats", List.of(gameId), null, null))
                .isEmpty();
        assertThat(statGameIds(
                        stranger.tester(), "volleyballStats", List.of(gameId), null, List.of(tokenOf(logger, gameId))))
                .containsExactly(gameId);
    }

    @Nested
    class SaveVolleyballStats {

        private static final String USER_ID = "integ-vb-stats-save";

        @Test
        void owner_canSaveStats_whenUserIsParticipant() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            String userId = getCurrentUserId(tester).toString();
            String gameId = createVolleyballIndoorGameAndGetId(tester);
            String teamId = addTeamInstanceAndGetId(tester, gameId, "Team A");
            addUserToTeamInstance(tester, teamId, userId);
            startGame(tester, gameId);

            tester.document("""
                            mutation {
                              saveVolleyballStats(input: {
                                userId: %s,
                                gameId: %s,
                                kills: 12,
                                attackErrors: 3,
                                attackAttempts: 20,
                                aces: 5,
                                serviceErrors: 2,
                                blocks: 4,
                                blockErrors: 1,
                                digs: 18,
                                receptionErrors: 2,
                                assists: 25
                              }) {
                                __typename
                                ... on SaveVolleyballStatsResponse {
                                  volleyballStats {
                                    id
                                    kills
                                    attackErrors
                                    attackAttempts
                                    aces
                                    blocks
                                    digs
                                    assists
                                    points
                                  }
                                }
                              }
                            }
                            """.formatted(userId, gameId))
                    .execute()
                    .path("saveVolleyballStats.__typename")
                    .entity(String.class)
                    .isEqualTo("SaveVolleyballStatsResponse")
                    .path("saveVolleyballStats.volleyballStats.kills")
                    .entity(Integer.class)
                    .isEqualTo(12)
                    .path("saveVolleyballStats.volleyballStats.aces")
                    .entity(Integer.class)
                    .isEqualTo(5)
                    .path("saveVolleyballStats.volleyballStats.blocks")
                    .entity(Integer.class)
                    .isEqualTo(4)
                    .path("saveVolleyballStats.volleyballStats.digs")
                    .entity(Integer.class)
                    .isEqualTo(18)
                    .path("saveVolleyballStats.volleyballStats.assists")
                    .entity(Integer.class)
                    .isEqualTo(25)
                    .path("saveVolleyballStats.volleyballStats.points")
                    .entity(Integer.class)
                    .isEqualTo(21);
        }

        @Test
        void saveStats_withoutParticipant_failsWithError() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-no-participant");

            String userId = getCurrentUserId(tester).toString();
            String gameId = createVolleyballIndoorGameAndGetId(tester);
            startGame(tester, gameId);

            tester.document("""
                            mutation {
                              saveVolleyballStats(input: {
                                userId: %s,
                                gameId: %s,
                                kills: 5
                              }) {
                                ... on SaveVolleyballStatsResponse {
                                  volleyballStats { id }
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
        void saveStats_wrongSportType_returnsInvalidSportTypeError() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-wrong-sport");

            String userId = getCurrentUserId(tester).toString();
            String gameId = createTennisSinglesGameAndGetId(tester);

            tester.document("""
                            mutation {
                              saveVolleyballStats(input: {
                                userId: %s,
                                gameId: %s,
                                kills: 5
                              }) {
                                __typename
                                ... on InvalidSportTypeError {
                                  message
                                }
                              }
                            }
                            """.formatted(userId, gameId))
                    .execute()
                    .path("saveVolleyballStats.__typename")
                    .entity(String.class)
                    .isEqualTo("InvalidSportTypeError");
        }
    }

    @Nested
    class SaveVolleyballStatsBulk {

        private static final String USER_ID = "integ-vb-stats-bulk";

        @Test
        void owner_canSaveBulkStats_forMultipleUsers() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);
            HttpGraphQlTester tester2 = authenticatedTester(USER_ID + "-user2");
            provisionUser(tester2);

            String user1Id = getCurrentUserId(tester).toString();
            String user2Id = getCurrentUserId(tester2).toString();
            String gameId = createVolleyballIndoorGameAndGetId(tester);

            String teamId = addTeamInstanceAndGetId(tester, gameId, "Team A");
            addUserToTeamInstance(tester, teamId, user1Id);
            addUserToTeamInstance(tester, teamId, user2Id);
            startGame(tester, gameId);

            tester.document("""
                            mutation {
                              saveVolleyballStatsBulk(input: {
                                gameId: %s,
                                stats: [
                                  {
                                    userId: %s,
                                    kills: 10,
                                    aces: 2,
                                    blocks: 3
                                  },
                                  {
                                    userId: %s,
                                    kills: 8,
                                    aces: 4,
                                    blocks: 1
                                  }
                                ]
                              }) {
                                __typename
                                ... on SaveVolleyballStatsBulkResponse {
                                  stats {
                                    id
                                    kills
                                    aces
                                    blocks
                                    points
                                  }
                                }
                              }
                            }
                            """.formatted(gameId, user1Id, user2Id))
                    .execute()
                    .path("saveVolleyballStatsBulk.__typename")
                    .entity(String.class)
                    .isEqualTo("SaveVolleyballStatsBulkResponse")
                    .path("saveVolleyballStatsBulk.stats")
                    .entityList(Object.class)
                    .hasSize(2);
        }
    }

    @Nested
    class QueryVolleyballStats {

        private static final String USER_ID = "integ-vb-stats-query";

        @Test
        void queryByGameId_returnsStatsForGame() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            String userId = getCurrentUserId(tester).toString();
            String gameId = createVolleyballBeachGameAndGetId(tester);
            String teamId = addTeamInstanceAndGetId(tester, gameId, "Team A");
            addUserToTeamInstance(tester, teamId, userId);
            startGame(tester, gameId);

            tester.document("""
                            mutation {
                              saveVolleyballStats(input: {
                                userId: %s,
                                gameId: %s,
                                kills: 7,
                                aces: 2,
                                blocks: 1
                              }) {
                                ... on SaveVolleyballStatsResponse {
                                  volleyballStats { id }
                                }
                              }
                            }
                            """.formatted(userId, gameId))
                    .execute()
                    .path("saveVolleyballStats.volleyballStats.id")
                    .hasValue();

            tester.document("""
                            query {
                              volleyballStats(
                                input: { gameIds: [%s] },
                                first: 10
                              ) {
                                edges {
                                  node {
                                    id
                                    kills
                                    aces
                                    blocks
                                    points
                                  }
                                }
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("volleyballStats.edges")
                    .entityList(Object.class)
                    .hasSize(1)
                    .path("volleyballStats.edges[0].node.kills")
                    .entity(Integer.class)
                    .isEqualTo(7)
                    .path("volleyballStats.edges[0].node.aces")
                    .entity(Integer.class)
                    .isEqualTo(2)
                    .path("volleyballStats.edges[0].node.blocks")
                    .entity(Integer.class)
                    .isEqualTo(1)
                    .path("volleyballStats.edges[0].node.points")
                    .entity(Integer.class)
                    .isEqualTo(10);
        }
    }
}
