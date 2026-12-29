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
                          createGame(input: {
                            requestId: "%s", sport: { basketball: { format: FIVE_ON_FIVE } },
                            localStart: "2026-04-01T18:00", timeZone: "UTC"
                          }) {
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

        @Test
        void aPlayer_canNeitherAddATeam_norRemoveTheirOwn_andTheOwnerCan() {
            Account owner = account("integ-participant-team-owner");
            Account player = account("integ-participant-team-player");
            String gameId = createBasketball5v5GameAndGetId(owner.tester());
            String teamId = addTeamInstanceAndGetId(owner.tester(), gameId, "Home");
            addUserToTeamInstance(owner.tester(), teamId, player.id().toString());
            String addTeam =
                    "addGameParticipant(input: { teamInstance: { requestId: \"%s\", gameId: %s, name: \"Away\" } })"
                            .formatted(UUID.randomUUID(), gameId);
            String removeTeam = "removeGameParticipant(input: { teamInstance: { id: %s } })".formatted(teamId);

            assertThat(mutationTypename(player, addTeam)).isEqualTo("RefusedError");
            assertThat(mutationTypename(player, removeTeam)).isEqualTo("RefusedError");
            assertThat(rosters.sidesOf(Long.valueOf(gameId))).containsExactly(Long.valueOf(teamId));

            assertThat(mutationTypename(owner, addTeam)).isEqualTo("AddGameParticipantResponse");
            assertThat(mutationTypename(owner, removeTeam)).isEqualTo("RemoveGameParticipantResponse");
        }

        @Test
        void aSinglesPlayer_canNeitherRemoveTheOther_norTheSideTheyLeft_andTheOwnerCan() {
            Account owner = account("integ-participant-singles-owner");
            Account opponent = account("integ-participant-singles-opponent");
            Long gameId = Long.valueOf(logTennisSingles(owner, me(), player(opponent), true));
            Long ownersPlace = rosters.sideOrNull(owner.id(), gameId);

            assertThat(mutationTypename(opponent, removeSingles(ownersPlace))).isEqualTo("RefusedError");
            assertThat(rosters.singlesSideHasNoPlayer(ownersPlace)).isFalse();

            assertThat(mutationTypename(owner, removeSingles(ownersPlace))).isEqualTo("RemoveGameParticipantResponse");
            assertThat(rosters.singlesSideHasNoPlayer(ownersPlace)).isTrue();
            assertThat(mutationTypename(opponent, removeSingles(ownersPlace))).isEqualTo("RefusedError");
            assertThat(rosters.sidesOf(gameId)).hasSize(2);

            assertThat(mutationTypename(owner, removeSingles(ownersPlace))).isEqualTo("RemoveGameParticipantResponse");
            assertThat(rosters.sidesOf(gameId)).hasSize(1);
        }

        @Test
        void aGuestInASinglesGame_isRemovedByTheOwner_notBySomebodyElse() {
            Account owner = account("integ-participant-guest-owner");
            Account outsider = account("integ-participant-guest-outsider");
            Long gameId = Long.valueOf(logTennisSingles(owner, me(), guest("Cy"), true));
            Long guestsPlace = rosters.sidesOf(gameId).getLast();

            assertThat(mutationTypename(outsider, removeSingles(guestsPlace))).isEqualTo("RefusedError");
            assertThat(rosters.sidesOf(gameId)).hasSize(2);

            assertThat(mutationTypename(owner, removeSingles(guestsPlace))).isEqualTo("RemoveGameParticipantResponse");
            assertThat(rosters.sidesOf(gameId)).containsExactly(rosters.sideOrNull(owner.id(), gameId));
        }

        private static String removeSingles(Long placeId) {
            return "removeGameParticipant(input: { individual: { id: %s } })".formatted(placeId);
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

            assertThat(rosters.countSides()).isZero();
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
        assertThat(rosters.guestNames()).isEmpty();

        assertThat(mutationTypename(owner, addGuest(teamId, longest))).isEqualTo("AddGuestToTeamInstanceResponse");
        assertThat(rosters.guestNames()).containsExactly(longest);
    }

    private static String addGuest(String teamId, String name) {
        return "addGuestToTeamInstance(input: { teamInstanceId: %s, displayName: \"%s\" })".formatted(teamId, name);
    }

    private static String createGameAndGetId(Account owner, String sport, String metadata) {
        Map<String, Object> created = mutation(
                owner,
                "createGame(input: { sport: { %s: { %s } }, requestId: \"%s\", localStart: \"2036-04-01T18:00\", timeZone: \"UTC\", visibility: PUBLIC })"
                        .formatted(sport, metadata, UUID.randomUUID()),
                "... on CreateGameResponse { game { id } }");
        assertThat(created).containsEntry("__typename", "CreateGameResponse");
        return (String) map(created.get("game")).get("id");
    }
}
