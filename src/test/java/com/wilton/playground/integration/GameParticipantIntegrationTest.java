package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class GameParticipantIntegrationTest extends AbstractIntegrationTest {

    private String createBasketball5v5GameAndGetId(HttpGraphQlTester tester) {
        return tester.document("""
                        mutation {
                          createGame(input: { basketball: {
                            requestId: "%s",
                            startDate: "2026-04-01T18:00:00Z",
                            metadata: { format: FIVE_ON_FIVE }
                          }}) {
                            ... on CreateGameResponse {
                              game {
                                id
                              }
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
        return addTeamInstanceAndGetId(tester, gameId, name, UUID.randomUUID());
    }

    private String addTeamInstanceAndGetId(HttpGraphQlTester tester, String gameId, String name, UUID requestId) {
        return tester.document("""
                        mutation {
                          addGameParticipant(input: { teamInstance: {
                            requestId: "%s",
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
                        """.formatted(requestId, gameId, name))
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

    private String addIndividualParticipantAndGetId(HttpGraphQlTester tester, String gameId, String userId) {
        return tester.document("""
                        mutation {
                          addGameParticipant(input: { individual: {
                            gameId: %s,
                            userId: %s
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
                        """.formatted(gameId, userId))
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
                                requestId: "%s",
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
                            """.formatted(UUID.randomUUID(), gameId))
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
        void theSameRequestIdTwice_returnsTheFirstTeam() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-same-request");
            String userId = getCurrentUserId(tester).toString();
            String gameId = createBasketball5v5GameAndGetId(tester);
            UUID requestId = UUID.randomUUID();

            String first = addTeamInstanceAndGetId(tester, gameId, "Team Alpha", requestId);
            addUserToTeamInstance(tester, first, userId);
            String second = addTeamInstanceAndGetId(tester, gameId, "Team Omega", requestId);

            assertThat(second).isEqualTo(first);
            GraphQlTester.Response participants =
                    tester.document("""
                            query {
                              game(id: %s) {
                                participants(first: 10) {
                                  edges {
                                    node {
                                      ... on TeamInstance {
                                        id
                                        name
                                        roster { ... on User { id } }
                                      }
                                    }
                                  }
                                }
                              }
                            }
                            """.formatted(gameId)).execute();
            participants
                    .path("game.participants.edges[*].node.name")
                    .entityList(String.class)
                    .containsExactly("Team Alpha");
            participants
                    .path("game.participants.edges[*].node.roster[*].id")
                    .entityList(String.class)
                    .containsExactly(userId);
        }

        @Test
        void addUserToTeamInstance_thenVerifyRoster() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-roster-add");

            String userId = getCurrentUserId(tester).toString();
            String gameId = createBasketball5v5GameAndGetId(tester);
            String teamInstanceId = addTeamInstanceAndGetId(tester, gameId, "Team Beta");

            tester.document("""
                            mutation {
                              addUserToTeamInstance(input: {
                                teamInstanceId: %s,
                                userId: %s
                              }) {
                                __typename
                                ... on AddUserToTeamInstanceResponse {
                                  teamInstance {
                                    id
                                    roster {
                                      ... on User { id }
                                    }
                                  }
                                }
                              }
                            }
                            """.formatted(teamInstanceId, userId))
                    .execute()
                    .path("addUserToTeamInstance.__typename")
                    .entity(String.class)
                    .isEqualTo("AddUserToTeamInstanceResponse")
                    .path("addUserToTeamInstance.teamInstance.id")
                    .entity(String.class)
                    .isEqualTo(teamInstanceId)
                    .path("addUserToTeamInstance.teamInstance.roster[0].id")
                    .entity(String.class)
                    .isEqualTo(userId);
        }

        @Test
        void removeUserFromTeamInstance_updatesRoster() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-roster-remove");

            String userId = getCurrentUserId(tester).toString();
            String gameId = createBasketball5v5GameAndGetId(tester);
            String teamInstanceId = addTeamInstanceAndGetId(tester, gameId, "Team Gamma");
            addUserToTeamInstance(tester, teamInstanceId, userId);

            tester.document("""
                            mutation {
                              removeUserFromTeamInstance(input: {
                                teamInstanceId: %s,
                                userId: %s
                              }) {
                                __typename
                                ... on RemoveUserFromTeamInstanceResponse {
                                  teamInstance {
                                    id
                                    roster {
                                      ... on User { id }
                                    }
                                  }
                                }
                              }
                            }
                            """.formatted(teamInstanceId, userId))
                    .execute()
                    .path("removeUserFromTeamInstance.__typename")
                    .entity(String.class)
                    .isEqualTo("RemoveUserFromTeamInstanceResponse")
                    .path("removeUserFromTeamInstance.teamInstance.id")
                    .entity(String.class)
                    .isEqualTo(teamInstanceId)
                    .path("removeUserFromTeamInstance.teamInstance.roster")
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

            String userId = getCurrentUserId(tester).toString();
            String gameId = createTennisSinglesGameAndGetId(tester);

            tester.document("""
                            mutation {
                              addGameParticipant(input: { individual: {
                                gameId: %s,
                                userId: %s
                              }}) {
                                __typename
                                ... on AddGameParticipantResponse {
                                  participant {
                                    ... on IndividualParticipant {
                                      id
                                      participant {
                                        ... on User {
                                          id
                                        }
                                      }
                                    }
                                  }
                                }
                              }
                            }
                            """.formatted(gameId, userId))
                    .execute()
                    .path("addGameParticipant.__typename")
                    .entity(String.class)
                    .isEqualTo("AddGameParticipantResponse")
                    .path("addGameParticipant.participant.participant.id")
                    .entity(String.class)
                    .isEqualTo(userId)
                    .path("addGameParticipant.participant.id")
                    .hasValue();
        }

        @Test
        void addIndividualParticipant_duplicateUser_returnsError() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-dup");

            String userId = getCurrentUserId(tester).toString();
            String gameId = createTennisSinglesGameAndGetId(tester);
            addIndividualParticipantAndGetId(tester, gameId, userId);

            tester.document("""
                            mutation {
                              addGameParticipant(input: { individual: {
                                gameId: %s,
                                userId: %s
                              }}) {
                                ... on AddGameParticipantResponse {
                                  participant { id }
                                }
                              }
                            }
                            """.formatted(gameId, userId))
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
            getCurrentUserId(tester);

            String gameId = createTennisSinglesGameAndGetId(tester);

            tester.document("""
                            mutation {
                              addGameParticipant(input: { teamInstance: {
                                requestId: "%s",
                                gameId: %s,
                                name: "Team X"
                              }}) {
                                __typename
                                ... on InvalidParticipantTypeError {
                                  message
                                }
                              }
                            }
                            """.formatted(UUID.randomUUID(), gameId))
                    .execute()
                    .path("addGameParticipant.__typename")
                    .entity(String.class)
                    .isEqualTo("InvalidParticipantTypeError");
        }
    }
}
