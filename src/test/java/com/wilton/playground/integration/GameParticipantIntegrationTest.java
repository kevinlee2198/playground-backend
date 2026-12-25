package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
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
        String longest = "a".repeat(100);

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

    @ParameterizedTest
    @ValueSource(strings = {"BASKETBALL", "TENNIS_SINGLES"})
    void aScoreOfNull_changesNothing(String kind) {
        Account owner = account("integ-null-score-owner");
        ScoredSide side = scoredSide(owner, kind);
        List<Map<String, Object>> before = savedRows(side.table());
        List<Map<String, Object>> revisions = savedRows("game_revision");

        assertThat(mutationTypename(owner, side.update("null"))).isEqualTo("UpdateGameParticipantResponse");
        assertThat(mutationTypename(owner, side.updateInABatch("null"))).isEqualTo("UpdateGameParticipantsResponse");

        assertThat(before).hasSize(1);
        assertThat(savedRows(side.table())).isEqualTo(before);
        assertThat(savedRows("game_revision")).isEqualTo(revisions);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
                    BASKETBALL        | { basketball: { score: 21 } } | { tennis: { setsWon: 2, sets: [] } }
                    TENNIS            | { tennis: { setsWon: 1, sets: [{ gamesWon: 6 }] } } | { basketball: { score: 21 } }
                    TENNIS_SINGLES    | { tennis: { setsWon: 1, sets: [{ gamesWon: 6 }] } } | { pickleball: { gamesWon: 2, games: [] } }
                    PICKLEBALL_SINGLES | { pickleball: { gamesWon: 1, games: [] } } | { tennis: { setsWon: 2, sets: [] } }
                    PICKLEBALL        | { pickleball: { gamesWon: 1, games: [] } } | { tennis: { setsWon: 2, sets: [] } }
                    BASEBALL          | { baseball: { score: 4 } } | { football: { score: 7 } }
                    FOOTBALL          | { football: { score: 7 } } | { baseball: { score: 4 } }
                    VOLLEYBALL        | { volleyball: { setsWon: 1, sets: [] } } | { pickleball: { gamesWon: 2, games: [] } }
                    """)
    void aScoreOfAnotherSport_isRefused(String kind, String score, String scoreOfAnotherSport) {
        Account owner = account("integ-other-score-owner");
        ScoredSide side = scoredSide(owner, kind);
        assertThat(mutationTypename(owner, side.update(score))).isEqualTo("UpdateGameParticipantResponse");
        List<Map<String, Object>> before = savedRows(side.table());

        assertRefused(owner, side.update(scoreOfAnotherSport));
        assertRefused(owner, side.updateInABatch(scoreOfAnotherSport));

        assertThat(before).hasSize(1);
        assertThat(savedRows(side.table())).isEqualTo(before);
    }

    private record ScoredSide(String kind, String id, String table) {

        private String update(String score) {
            return "updateGameParticipant(input: { %s: { id: %s, metadata: %s } })".formatted(kind, id, score);
        }

        private String updateInABatch(String score) {
            return "updateGameParticipants(input: { %ss: { %ss: [{ id: %s, metadata: %s }] } })"
                    .formatted(kind, kind, id, score);
        }
    }

    private ScoredSide scoredSide(Account owner, String kind) {
        return switch (kind) {
            case "BASEBALL" -> teamSide(owner, "baseball", "innings: 9");
            case "BASKETBALL" -> teamSide(owner, "basketball", "format: FIVE_ON_FIVE");
            case "FOOTBALL" -> teamSide(owner, "football", "format: FLAG_FOOTBALL");
            case "PICKLEBALL" -> teamSide(owner, "pickleball", "format: DOUBLES");
            case "TENNIS" -> teamSide(owner, "tennis", "format: DOUBLES");
            case "VOLLEYBALL" -> teamSide(owner, "volleyball", "format: INDOOR");
            case "TENNIS_SINGLES" -> singlesSide(owner, "tennis");
            case "PICKLEBALL_SINGLES" -> singlesSide(owner, "pickleball");
            default -> throw new IllegalArgumentException(kind);
        };
    }

    private ScoredSide teamSide(Account owner, String sport, String metadata) {
        String teamId = addTeamInstanceAndGetId(owner.tester(), createGameAndGetId(owner, sport, metadata), "Aces");
        return new ScoredSide("teamInstance", teamId, sport + "_team_metadata");
    }

    private ScoredSide singlesSide(Account owner, String sport) {
        String gameId = createGameAndGetId(owner, sport, "format: SINGLES");
        String participantId = addIndividualParticipantAndGetId(
                owner.tester(), gameId, owner.id().toString());
        return new ScoredSide("individual", participantId, sport + "_individual_metadata");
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

    private List<Map<String, Object>> savedRows(String table) {
        return jdbcTemplate.queryForList("SELECT * FROM " + table);
    }
}
