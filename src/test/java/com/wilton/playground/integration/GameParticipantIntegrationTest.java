package com.wilton.playground.integration;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class GameParticipantIntegrationTest extends AbstractIntegrationTest {

    private String createPlayerAndGetId(HttpGraphQlTester tester) {
        return tester.document("""
                        mutation {
                          createPlayer(input: { age: 25 }) {
                            ... on CreatePlayerResponse {
                              player {
                                id
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("createPlayer.player.id")
                .entity(String.class)
                .get();
    }

    private String createBasketball5v5GameAndGetId(HttpGraphQlTester tester) {
        return tester.document("""
                        mutation {
                          createGame(input: { basketball: {
                            startDate: "2026-04-01T18:00:00Z",
                            metadata: { subtype: FIVE_ON_FIVE }
                          }}) {
                            ... on CreateGameResponse {
                              game {
                                id
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    private String createTennisSinglesGameAndGetId(HttpGraphQlTester tester) {
        return tester.document("""
                        mutation {
                          createGame(input: { tennis: {
                            startDate: "2026-04-01T18:00:00Z",
                            metadata: { subtype: SINGLES, bestOf: 3 }
                          }}) {
                            ... on CreateGameResponse {
                              game {
                                id
                              }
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
                                ... on TeamInstance {
                                  id
                                }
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

    private String addIndividualParticipantAndGetId(HttpGraphQlTester tester, String gameId, String playerId) {
        return tester.document("""
                        mutation {
                          addGameParticipant(input: { individual: {
                            gameId: %s,
                            playerId: %s
                          }}) {
                            ... on AddGameParticipantResponse {
                              participant {
                                ... on IndividualParticipant {
                                  id
                                }
                              }
                            }
                          }
                        }
                        """.formatted(gameId, playerId))
                .execute()
                .path("addGameParticipant.participant.id")
                .entity(String.class)
                .get();
    }

    @Nested
    class TeamParticipant {

        private static final String USER_ID = "integ-participant-team";

        @Test
        void addTeamInstance_thenQueryParticipants_returnsTeam() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            String gameId = createBasketball5v5GameAndGetId(tester);

            tester.document("""
                            mutation {
                              addGameParticipant(input: { teamInstance: {
                                gameId: %s,
                                name: "Team Alpha"
                              }}) {
                                __typename
                                ... on AddGameParticipantResponse {
                                  participant {
                                    ... on TeamInstance {
                                      id
                                      name
                                    }
                                  }
                                }
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("addGameParticipant.__typename")
                    .entity(String.class)
                    .isEqualTo("AddGameParticipantResponse")
                    .path("addGameParticipant.participant.name")
                    .entity(String.class)
                    .isEqualTo("Team Alpha")
                    .path("addGameParticipant.participant.id")
                    .hasValue();

            tester.document("""
                            query {
                              game(id: %s) {
                                participants(first: 10) {
                                  edges {
                                    node {
                                      ... on TeamInstance {
                                        id
                                        name
                                      }
                                    }
                                  }
                                }
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("game.participants.edges[0].node.name")
                    .entity(String.class)
                    .isEqualTo("Team Alpha");
        }

        @Test
        void addPlayerToTeamInstance_thenVerifyRoster() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-roster-add");

            String playerId = createPlayerAndGetId(tester);
            String gameId = createBasketball5v5GameAndGetId(tester);
            String teamInstanceId = addTeamInstanceAndGetId(tester, gameId, "Team Beta");

            tester.document("""
                            mutation {
                              addPlayerToTeamInstance(input: {
                                teamInstanceId: %s,
                                playerId: %s
                              }) {
                                __typename
                                ... on AddPlayerToTeamInstanceResponse {
                                  teamInstance {
                                    id
                                    players {
                                      id
                                    }
                                  }
                                }
                              }
                            }
                            """.formatted(teamInstanceId, playerId))
                    .execute()
                    .path("addPlayerToTeamInstance.__typename")
                    .entity(String.class)
                    .isEqualTo("AddPlayerToTeamInstanceResponse")
                    .path("addPlayerToTeamInstance.teamInstance.id")
                    .entity(String.class)
                    .isEqualTo(teamInstanceId)
                    .path("addPlayerToTeamInstance.teamInstance.players[0].id")
                    .entity(String.class)
                    .isEqualTo(playerId);
        }

        @Test
        void removePlayerFromTeamInstance_updatesRoster() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-roster-remove");

            String playerId = createPlayerAndGetId(tester);
            String gameId = createBasketball5v5GameAndGetId(tester);
            String teamInstanceId = addTeamInstanceAndGetId(tester, gameId, "Team Gamma");
            addPlayerToTeamInstance(tester, teamInstanceId, playerId);

            tester.document("""
                            mutation {
                              removePlayerFromTeamInstance(input: {
                                teamInstanceId: %s,
                                playerId: %s
                              }) {
                                __typename
                                ... on RemovePlayerFromTeamInstanceResponse {
                                  teamInstance {
                                    id
                                    players {
                                      id
                                    }
                                  }
                                }
                              }
                            }
                            """.formatted(teamInstanceId, playerId))
                    .execute()
                    .path("removePlayerFromTeamInstance.__typename")
                    .entity(String.class)
                    .isEqualTo("RemovePlayerFromTeamInstanceResponse")
                    .path("removePlayerFromTeamInstance.teamInstance.id")
                    .entity(String.class)
                    .isEqualTo(teamInstanceId)
                    .path("removePlayerFromTeamInstance.teamInstance.players")
                    .entityList(Object.class)
                    .hasSize(0);
        }
    }

    @Nested
    class IndividualParticipant {

        private static final String USER_ID = "integ-participant-individual";

        @Test
        void addIndividualParticipant_returnsParticipant() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            String playerId = createPlayerAndGetId(tester);
            String gameId = createTennisSinglesGameAndGetId(tester);

            tester.document("""
                            mutation {
                              addGameParticipant(input: { individual: {
                                gameId: %s,
                                playerId: %s
                              }}) {
                                __typename
                                ... on AddGameParticipantResponse {
                                  participant {
                                    ... on IndividualParticipant {
                                      id
                                      player {
                                        id
                                      }
                                    }
                                  }
                                }
                              }
                            }
                            """.formatted(gameId, playerId))
                    .execute()
                    .path("addGameParticipant.__typename")
                    .entity(String.class)
                    .isEqualTo("AddGameParticipantResponse")
                    .path("addGameParticipant.participant.player.id")
                    .entity(String.class)
                    .isEqualTo(playerId)
                    .path("addGameParticipant.participant.id")
                    .hasValue();
        }

        @Test
        void addIndividualParticipant_duplicatePlayer_returnsError() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-dup");

            String playerId = createPlayerAndGetId(tester);
            String gameId = createTennisSinglesGameAndGetId(tester);
            addIndividualParticipantAndGetId(tester, gameId, playerId);

            tester.document("""
                            mutation {
                              addGameParticipant(input: { individual: {
                                gameId: %s,
                                playerId: %s
                              }}) {
                                ... on AddGameParticipantResponse {
                                  participant { id }
                                }
                              }
                            }
                            """.formatted(gameId, playerId))
                    .execute()
                    .errors()
                    .expect(error -> "BAD_REQUEST".equals(error.getExtensions().get("classification")))
                    .verify();
        }
    }

    @Nested
    class RemoveParticipant {

        private static final String USER_ID = "integ-participant-remove";

        @Test
        void removeTeamInstance_removesFromGame() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            String gameId = createBasketball5v5GameAndGetId(tester);
            String teamInstanceId = addTeamInstanceAndGetId(tester, gameId, "Team Delta");

            tester.document("""
                            mutation {
                              removeGameParticipant(input: { teamInstance: { id: %s } }) {
                                __typename
                                ... on RemoveGameParticipantResponse {
                                  id
                                }
                              }
                            }
                            """.formatted(teamInstanceId))
                    .execute()
                    .path("removeGameParticipant.__typename")
                    .entity(String.class)
                    .isEqualTo("RemoveGameParticipantResponse")
                    .path("removeGameParticipant.id")
                    .entity(String.class)
                    .isEqualTo(teamInstanceId);

            tester.document("""
                            query {
                              game(id: %s) {
                                participants(first: 10) {
                                  edges {
                                    node {
                                      id
                                    }
                                  }
                                }
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("game.participants.edges")
                    .entityList(Object.class)
                    .hasSize(0);
        }
    }

    @Nested
    class MetadataResolution {

        private static final String USER_ID = "integ-participant-metadata";

        @Test
        void teamMetadata_resolvesBasketballParticipantMetadata() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            String gameId = createBasketball5v5GameAndGetId(tester);
            addTeamInstanceAndGetId(tester, gameId, "Team Epsilon");

            // Metadata is null initially (no score set); verifies the @BatchMapping path resolves without error
            tester.document("""
                            query {
                              game(id: %s) {
                                participants(first: 10) {
                                  edges {
                                    node {
                                      ... on TeamInstance {
                                        id
                                        name
                                        metadata {
                                          ... on BasketballParticipantMetadata {
                                            score
                                          }
                                        }
                                      }
                                    }
                                  }
                                }
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .errors()
                    .verify()
                    .path("game.participants.edges[0].node.name")
                    .entity(String.class)
                    .isEqualTo("Team Epsilon")
                    .path("game.participants.edges[0].node.metadata.score")
                    .entity(Integer.class)
                    .isEqualTo(0);
        }
    }

    @Nested
    class ParticipantTypeEnforcement {

        private static final String USER_ID = "integ-participant-type-enforce";

        @Test
        void addTeamInstance_toSinglesGame_returnsInvalidParticipantTypeError() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);
            createPlayerAndGetId(tester);

            String gameId = createTennisSinglesGameAndGetId(tester);

            tester.document("""
                            mutation {
                              addGameParticipant(input: { teamInstance: {
                                gameId: %s,
                                name: "Team X"
                              }}) {
                                __typename
                                ... on InvalidParticipantTypeError {
                                  message
                                }
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("addGameParticipant.__typename")
                    .entity(String.class)
                    .isEqualTo("InvalidParticipantTypeError");
        }
    }
}
