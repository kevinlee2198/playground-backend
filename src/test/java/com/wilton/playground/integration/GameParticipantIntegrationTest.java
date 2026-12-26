package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class GameParticipantIntegrationTest extends AbstractGameRecordingIntegrationTest {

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
    class ScoreResolution {

        private static final String USER_ID = "integ-participant-score";

        @Test
        void aNewTeam_hasNoScore() {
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
                                        score { __typename }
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
                    .path("game.participants.edges[0].node.score")
                    .valueIsNull();
        }
    }

    @Nested
    class ParticipantTypeEnforcement {

        private static final String USER_ID = "integ-participant-type-enforce";

        @Test
        void aTeamInASinglesGame_andAPlayerInATeamGame_areRefused() {
            Account owner = account(USER_ID);
            String singlesId = createTennisSinglesGameAndGetId(owner.tester());
            String teamGameId = createBasketball5v5GameAndGetId(owner.tester());

            assertRefused(
                    owner,
                    "addGameParticipant(input: { teamInstance: { requestId: \"%s\", gameId: %s, name: \"Team X\" } })"
                            .formatted(UUID.randomUUID(), singlesId));
            assertRefused(
                    owner,
                    "addGameParticipant(input: { individual: { gameId: %s, userId: %s } })"
                            .formatted(teamGameId, owner.id()));

            assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM team_instance", Long.class))
                    .isZero();
            assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM individual_participant", Long.class))
                    .isZero();
        }
    }

    @Nested
    class Places {

        private Account owner;
        private Account partner;
        private Account late;
        private String teamId;

        @BeforeEach
        void aDoublesTeamWithOnePlaceLeft() {
            owner = account("integ-places-owner");
            partner = account("integ-places-partner");
            late = account("integ-places-late");
            teamId = addTeamInstanceAndGetId(
                    owner.tester(), createGameAndGetId(owner, "tennis", "format: DOUBLES"), "Aces");
            addUserToTeamInstance(owner.tester(), teamId, owner.id().toString());
        }

        @Test
        void joiningAFullTeam_isRefused() {
            assertThat(mutationTypename(partner, addUser(partner))).isEqualTo("AddUserToTeamInstanceResponse");

            assertRefused(late, addUser(late));

            assertThat(rosterOf(teamId)).containsExactlyInAnyOrder(owner.id(), partner.id());
        }

        @Test
        void joiningTheSameTeamAgain_works() {
            addUserToTeamInstance(partner.tester(), teamId, partner.id().toString());

            assertThat(mutationTypename(partner, addUser(partner))).isEqualTo("AddUserToTeamInstanceResponse");

            assertThat(rosterOf(teamId)).containsExactlyInAnyOrder(owner.id(), partner.id());
        }

        private String addUser(Account account) {
            return "addUserToTeamInstance(input: { teamInstanceId: %s, userId: %s })".formatted(teamId, account.id());
        }
    }

    @Test
    void aGuestName_thatIsBlankOrTooLong_isInput_andTheLongestOneIsSaved() {
        Account owner = account("integ-guest-name-owner");
        String teamId =
                addTeamInstanceAndGetId(owner.tester(), createBasketball5v5GameAndGetId(owner.tester()), "Aces");
        String longest = "a".repeat(50);

        assertThat(mutationTypename(owner, addGuest(teamId, "  "))).isEqualTo("InputError");
        assertThat(mutationTypename(owner, addGuest(teamId, longest + "a"))).isEqualTo("InputError");
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM guest_participant", Long.class))
                .isZero();

        assertThat(mutationTypename(owner, addGuest(teamId, longest))).isEqualTo("AddGuestToTeamInstanceResponse");
        assertThat(jdbcTemplate.queryForList("SELECT display_name FROM guest_participant", String.class))
                .containsExactly(longest);
    }

    private static String addGuest(String teamId, String name) {
        return "addGuestToTeamInstance(input: { teamInstanceId: %s, displayName: \"%s\" })".formatted(teamId, name);
    }

    private static String createGameAndGetId(Account owner, String sport, String metadata) {
        Map<String, Object> created = mutation(
                owner,
                "createGame(input: { %s: { requestId: \"%s\", startDate: \"2026-04-01T18:00:00Z\", metadata: { %s }, visibility: PUBLIC } })"
                        .formatted(sport, UUID.randomUUID(), metadata),
                "... on CreateGameResponse { game { id } }");
        assertThat(created).containsEntry("__typename", "CreateGameResponse");
        return (String) map(created.get("game")).get("id");
    }
}
