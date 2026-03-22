package com.wilton.playground.integration;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class VolleyballIntegrationTest extends AbstractIntegrationTest {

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

    private void addPlayerToTeamInstance(HttpGraphQlTester tester, String teamInstanceId, String playerId) {
        tester.document("""
                        mutation {
                          addPlayerToTeamInstance(input: {
                            teamInstanceId: %s,
                            playerId: %s
                          }) {
                            ... on AddPlayerToTeamInstanceResponse {
                              teamInstance { id }
                            }
                          }
                        }
                        """.formatted(teamInstanceId, playerId))
                .execute()
                .path("addPlayerToTeamInstance.teamInstance.id")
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
        void updateTeamInstanceWithVolleyballMetadata_setsScoreAndSets() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            String playerId = getPlayerIdForUser(tester);
            String gameId = createVolleyballIndoorGameAndGetId(tester);
            String teamId = addTeamInstanceAndGetId(tester, gameId, "Team A");
            addPlayerToTeamInstance(tester, teamId, playerId);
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

    @Nested
    class SaveVolleyballStatistics {

        private static final String USER_ID = "integ-vb-stats-save";

        @Test
        void owner_canSaveStatistics_whenPlayerIsParticipant() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            String playerId = getPlayerIdForUser(tester);
            String gameId = createVolleyballIndoorGameAndGetId(tester);
            String teamId = addTeamInstanceAndGetId(tester, gameId, "Team A");
            addPlayerToTeamInstance(tester, teamId, playerId);
            startGame(tester, gameId);

            tester.document("""
                            mutation {
                              saveVolleyballStatistics(input: {
                                playerId: %s,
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
                                ... on SaveVolleyballStatisticsResponse {
                                  volleyballStatistics {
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
                            """.formatted(playerId, gameId))
                    .execute()
                    .path("saveVolleyballStatistics.__typename")
                    .entity(String.class)
                    .isEqualTo("SaveVolleyballStatisticsResponse")
                    .path("saveVolleyballStatistics.volleyballStatistics.kills")
                    .entity(Integer.class)
                    .isEqualTo(12)
                    .path("saveVolleyballStatistics.volleyballStatistics.aces")
                    .entity(Integer.class)
                    .isEqualTo(5)
                    .path("saveVolleyballStatistics.volleyballStatistics.blocks")
                    .entity(Integer.class)
                    .isEqualTo(4)
                    .path("saveVolleyballStatistics.volleyballStatistics.digs")
                    .entity(Integer.class)
                    .isEqualTo(18)
                    .path("saveVolleyballStatistics.volleyballStatistics.assists")
                    .entity(Integer.class)
                    .isEqualTo(25)
                    .path("saveVolleyballStatistics.volleyballStatistics.points")
                    .entity(Integer.class)
                    .isEqualTo(21); // kills(12) + aces(5) + blocks(4) = 21
        }

        @Test
        void saveStatistics_withoutParticipant_failsWithError() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-no-participant");

            String playerId = getPlayerIdForUser(tester);
            String gameId = createVolleyballIndoorGameAndGetId(tester);
            startGame(tester, gameId);

            tester.document("""
                            mutation {
                              saveVolleyballStatistics(input: {
                                playerId: %s,
                                gameId: %s,
                                kills: 5
                              }) {
                                ... on SaveVolleyballStatisticsResponse {
                                  volleyballStatistics { id }
                                }
                              }
                            }
                            """.formatted(playerId, gameId))
                    .execute()
                    .errors()
                    .expect(error -> "BAD_REQUEST".equals(error.getExtensions().get("classification")))
                    .verify();
        }

        @Test
        void saveStatistics_wrongSportType_returnsInvalidSportTypeError() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-wrong-sport");

            String playerId = getPlayerIdForUser(tester);
            String gameId = createTennisSinglesGameAndGetId(tester);

            tester.document("""
                            mutation {
                              saveVolleyballStatistics(input: {
                                playerId: %s,
                                gameId: %s,
                                kills: 5
                              }) {
                                __typename
                                ... on InvalidSportTypeError {
                                  message
                                }
                              }
                            }
                            """.formatted(playerId, gameId))
                    .execute()
                    .path("saveVolleyballStatistics.__typename")
                    .entity(String.class)
                    .isEqualTo("InvalidSportTypeError");
        }
    }

    @Nested
    class SaveVolleyballStatisticsBulk {

        private static final String USER_ID = "integ-vb-stats-bulk";

        @Test
        void owner_canSaveBulkStatistics_forMultiplePlayers() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);
            HttpGraphQlTester tester2 = authenticatedTester(USER_ID + "-player2");
            provisionUser(tester2);

            String player1Id = getPlayerIdForUser(tester);
            String player2Id = getPlayerIdForUser(tester2);
            String gameId = createVolleyballIndoorGameAndGetId(tester);

            String teamId = addTeamInstanceAndGetId(tester, gameId, "Team A");
            addPlayerToTeamInstance(tester, teamId, player1Id);
            addPlayerToTeamInstance(tester, teamId, player2Id);
            startGame(tester, gameId);

            tester.document("""
                            mutation {
                              saveVolleyballStatisticsBulk(input: {
                                gameId: %s,
                                statistics: [
                                  {
                                    playerId: %s,
                                    kills: 10,
                                    aces: 2,
                                    blocks: 3
                                  },
                                  {
                                    playerId: %s,
                                    kills: 8,
                                    aces: 4,
                                    blocks: 1
                                  }
                                ]
                              }) {
                                __typename
                                ... on SaveVolleyballStatisticsBulkResponse {
                                  statistics {
                                    id
                                    kills
                                    aces
                                    blocks
                                    points
                                  }
                                }
                              }
                            }
                            """.formatted(gameId, player1Id, player2Id))
                    .execute()
                    .path("saveVolleyballStatisticsBulk.__typename")
                    .entity(String.class)
                    .isEqualTo("SaveVolleyballStatisticsBulkResponse")
                    .path("saveVolleyballStatisticsBulk.statistics")
                    .entityList(Object.class)
                    .hasSize(2);
        }
    }

    @Nested
    class QueryVolleyballStatistics {

        private static final String USER_ID = "integ-vb-stats-query";

        @Test
        void queryByGameId_returnsStatisticsForGame() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            String playerId = getPlayerIdForUser(tester);
            String gameId = createVolleyballBeachGameAndGetId(tester);
            String teamId = addTeamInstanceAndGetId(tester, gameId, "Team A");
            addPlayerToTeamInstance(tester, teamId, playerId);
            startGame(tester, gameId);

            // Save statistics first
            tester.document("""
                            mutation {
                              saveVolleyballStatistics(input: {
                                playerId: %s,
                                gameId: %s,
                                kills: 7,
                                aces: 2,
                                blocks: 1
                              }) {
                                ... on SaveVolleyballStatisticsResponse {
                                  volleyballStatistics { id }
                                }
                              }
                            }
                            """.formatted(playerId, gameId))
                    .execute()
                    .path("saveVolleyballStatistics.volleyballStatistics.id")
                    .hasValue();

            // Query by gameId
            tester.document("""
                            query {
                              volleyballStatistics(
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
                    .path("volleyballStatistics.edges")
                    .entityList(Object.class)
                    .hasSize(1)
                    .path("volleyballStatistics.edges[0].node.kills")
                    .entity(Integer.class)
                    .isEqualTo(7)
                    .path("volleyballStatistics.edges[0].node.aces")
                    .entity(Integer.class)
                    .isEqualTo(2)
                    .path("volleyballStatistics.edges[0].node.blocks")
                    .entity(Integer.class)
                    .isEqualTo(1)
                    .path("volleyballStatistics.edges[0].node.points")
                    .entity(Integer.class)
                    .isEqualTo(10); // kills(7) + aces(2) + blocks(1) = 10
        }
    }
}
