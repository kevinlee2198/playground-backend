package com.wilton.playground.integration;

import static com.wilton.playground.integration.StatsTestClient.assertAssistsSaved;
import static com.wilton.playground.integration.StatsTestClient.row;
import static com.wilton.playground.integration.StatsTestClient.save;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;

class GameIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private String createBasketballGameAndGetId(HttpGraphQlTester tester) {
        return tester.document("""
                        mutation {
                          createGame(input: { basketball: {
                            requestId: "%s",
                            localStart: "2026-04-01T18:00", timeZone: "UTC",
                            description: "Pickup game",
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

    private void startGame(HttpGraphQlTester tester, String gameId) {
        tester.document("""
                        mutation {
                          startGame(input: { id: %s }) {
                            ... on StartGameResponse { game { id } }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("startGame.game.id")
                .hasValue();
    }

    private void endGame(HttpGraphQlTester tester, String gameId) {
        tester.document("""
                        mutation {
                          endGame(input: { id: %s }) {
                            ... on EndGameResponse { game { id } }
                          }
                        }
                        """.formatted(gameId)).execute().path("endGame.game.id").hasValue();
    }

    private void finalizeGameResults(HttpGraphQlTester tester, String gameId) {
        tester.document("""
                        mutation {
                          finalizeGameResults(input: { id: %s }) {
                            ... on FinalizeGameResultsResponse { game { id } }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("finalizeGameResults.game.id")
                .hasValue();
    }

    private void queryGameAndExpectNotFound(HttpGraphQlTester tester, String gameId) {
        tester.document("""
                        query {
                          game(id: %s) {
                            id
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .errors()
                .expect(error -> "NOT_FOUND".equals(error.getExtensions().get("classification")))
                .verify()
                .path("game")
                .valueIsNull();
    }

    @Nested
    class CreateGame {

        private static final String USER_ID = "integ-game-create";

        @Test
        void createBasketballGame_returnsGameWithMetadata() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            tester.document("""
                            mutation {
                              createGame(input: { basketball: {
                                requestId: "%s",
                                localStart: "2026-04-01T18:00", timeZone: "UTC",
                                description: "Pickup game",
                                metadata: { format: FIVE_ON_FIVE }
                              }}) {
                                ... on CreateGameResponse {
                                  game {
                                    id
                                    sportType
                                    gameStatus
                                    description
                                    visibility
                                    metadata {
                                      ... on BasketballGameMetadata {
                                        format
                                      }
                                    }
                                  }
                                }
                              }
                            }
                            """.formatted(UUID.randomUUID()))
                    .execute()
                    .path("createGame.game.id")
                    .hasValue()
                    .path("createGame.game.sportType")
                    .entity(String.class)
                    .isEqualTo("BASKETBALL")
                    .path("createGame.game.gameStatus")
                    .entity(String.class)
                    .isEqualTo("SCHEDULED")
                    .path("createGame.game.description")
                    .entity(String.class)
                    .isEqualTo("Pickup game")
                    .path("createGame.game.visibility")
                    .entity(String.class)
                    .isEqualTo("PUBLIC")
                    .path("createGame.game.metadata.format")
                    .entity(String.class)
                    .isEqualTo("FIVE_ON_FIVE");
        }

        @Test
        void createTennisGame_returnsGameWithMetadata() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-tennis");

            tester.document("""
                            mutation {
                              createGame(input: { tennis: {
                                requestId: "%s",
                                localStart: "2026-04-01T18:00", timeZone: "UTC",
                                metadata: { format: SINGLES, bestOf: 3 }
                              }}) {
                                ... on CreateGameResponse {
                                  game {
                                    id
                                    sportType
                                    gameStatus
                                    metadata {
                                      ... on TennisGameMetadata {
                                        format
                                        bestOf
                                      }
                                    }
                                  }
                                }
                              }
                            }
                            """.formatted(UUID.randomUUID()))
                    .execute()
                    .path("createGame.game.id")
                    .hasValue()
                    .path("createGame.game.sportType")
                    .entity(String.class)
                    .isEqualTo("TENNIS")
                    .path("createGame.game.gameStatus")
                    .entity(String.class)
                    .isEqualTo("SCHEDULED")
                    .path("createGame.game.metadata.format")
                    .entity(String.class)
                    .isEqualTo("SINGLES")
                    .path("createGame.game.metadata.bestOf")
                    .entity(Integer.class)
                    .isEqualTo(3);
        }

        @Test
        void createTennisGame_withOnlyAFormat_answersNullForTheRulesNobodyChose() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-tennis-no-rules");

            tester.document("""
                            mutation {
                              createGame(input: { tennis: {
                                requestId: "%s",
                                localStart: "2026-04-01T18:00", timeZone: "UTC",
                                metadata: { format: SINGLES }
                              }}) {
                                ... on CreateGameResponse {
                                  game {
                                    metadata {
                                      ... on TennisGameMetadata {
                                        bestOf
                                        tiebreakFinalSet
                                      }
                                    }
                                  }
                                }
                              }
                            }
                            """.formatted(UUID.randomUUID()))
                    .execute()
                    .path("createGame.game.metadata.bestOf")
                    .valueIsNull()
                    .path("createGame.game.metadata.tiebreakFinalSet")
                    .valueIsNull();
        }

        @Test
        void createFootballGame_returnsGameWithMetadata() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-football");

            tester.document("""
                            mutation {
                              createGame(input: { football: {
                                requestId: "%s",
                                localStart: "2026-04-01T18:00", timeZone: "UTC",
                                metadata: { format: FLAG_FOOTBALL }
                              }}) {
                                ... on CreateGameResponse {
                                  game {
                                    id
                                    sportType
                                    gameStatus
                                    metadata {
                                      ... on FootballGameMetadata {
                                        format
                                      }
                                    }
                                  }
                                }
                              }
                            }
                            """.formatted(UUID.randomUUID()))
                    .execute()
                    .path("createGame.game.id")
                    .hasValue()
                    .path("createGame.game.sportType")
                    .entity(String.class)
                    .isEqualTo("FOOTBALL")
                    .path("createGame.game.gameStatus")
                    .entity(String.class)
                    .isEqualTo("SCHEDULED")
                    .path("createGame.game.metadata.format")
                    .entity(String.class)
                    .isEqualTo("FLAG_FOOTBALL");
        }
    }

    @Nested
    class QueryGame {

        private static final String USER_ID = "integ-game-query";

        @Test
        void game_byId_returnsGame() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            String gameId = createBasketballGameAndGetId(tester);

            tester.document("""
                            query {
                              game(id: %s) {
                                id
                                sportType
                                gameStatus
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("game.id")
                    .entity(String.class)
                    .isEqualTo(gameId)
                    .path("game.sportType")
                    .entity(String.class)
                    .isEqualTo("BASKETBALL")
                    .path("game.gameStatus")
                    .entity(String.class)
                    .isEqualTo("SCHEDULED");
        }

        @Test
        void game_notFound_returnsNull() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-notfound");

            queryGameAndExpectNotFound(tester, "999999999");
        }

        @Test
        void game_unauthenticated_returnsGameWithSubFields() {
            HttpGraphQlTester authedTester = authenticatedTester(USER_ID + "-anon");
            String gameId = createBasketballGameAndGetId(authedTester);

            graphQlTester
                    .document("""
                            query {
                              game(id: %s) {
                                id
                                sportType
                                gameStatus
                                metadata {
                                  ... on BasketballGameMetadata {
                                    format
                                  }
                                }
                                participants(first: 10) {
                                  edges { node { id } }
                                }
                                media(first: 10) {
                                  edges { node { id } }
                                }
                                members(first: 10) {
                                  edges { node { id } }
                                }
                                can(action: UPDATE)
                                viewerFollowingUsers {
                                  nodes { id }
                                }
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("game.id")
                    .entity(String.class)
                    .isEqualTo(gameId)
                    .path("game.sportType")
                    .entity(String.class)
                    .isEqualTo("BASKETBALL")
                    .path("game.gameStatus")
                    .entity(String.class)
                    .isEqualTo("SCHEDULED")
                    .path("game.metadata.format")
                    .entity(String.class)
                    .isEqualTo("FIVE_ON_FIVE")
                    .path("game.participants.edges")
                    .entityList(Object.class)
                    .hasSize(0)
                    .path("game.media.edges")
                    .entityList(Object.class)
                    .hasSize(0)
                    .path("game.members.edges")
                    .entityList(Object.class)
                    .hasSize(1)
                    .path("game.can")
                    .entity(Boolean.class)
                    .isEqualTo(false)
                    .path("game.viewerFollowingUsers.nodes")
                    .entityList(Object.class)
                    .hasSize(0);
        }
    }

    @Nested
    class FilterGamesByStatus {

        private String upcomingId;
        private String finishedId;
        private String confirmedId;

        @BeforeEach
        void createOneGamePerStatus() {
            HttpGraphQlTester tester = authenticatedTester("integ-game-status-filter");
            upcomingId = createBasketballGameAndGetId(tester);
            finishedId = createBasketballGameAndGetId(tester);
            startGame(tester, finishedId);
            endGame(tester, finishedId);
            confirmedId = createBasketballGameAndGetId(tester);
            startGame(tester, confirmedId);
            endGame(tester, confirmedId);
            finalizeGameResults(tester, confirmedId);
        }

        @Test
        void severalStatuses_returnGamesInAnyOfThem() {
            assertThat(gameIds("[COMPLETE, FINALIZED]")).containsExactlyInAnyOrder(finishedId, confirmedId);
        }

        @Test
        void oneStatus_returnsOnlyGamesInIt() {
            assertThat(gameIds("[FINALIZED]")).containsExactly(confirmedId);
        }

        @ParameterizedTest
        @ValueSource(strings = {"null", "[]"})
        void nullOrEmpty_returnsEveryStatus(String gameStatuses) {
            assertThat(gameIds(gameStatuses)).containsExactlyInAnyOrder(upcomingId, finishedId, confirmedId);
        }

        private List<String> gameIds(String gameStatuses) {
            return graphQlTester
                    .document("""
                            query {
                              games(input: { gameStatuses: %s }, first: 10) { edges { node { id } } }
                            }
                            """.formatted(gameStatuses))
                    .execute()
                    .path("games.edges[*].node.id")
                    .entityList(String.class)
                    .get();
        }
    }

    @Nested
    class UpdateGame {

        private static final String USER_ID = "integ-game-update";

        @Test
        void updateGame_changesDescription() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            String gameId = createBasketballGameAndGetId(tester);

            tester.document("""
                            mutation {
                              updateGame(input: { id: %s, description: "Updated description" }) {
                                ... on UpdateGameResponse {
                                  game {
                                    id
                                    description
                                    sportType
                                    gameStatus
                                  }
                                }
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("updateGame.game.id")
                    .entity(String.class)
                    .isEqualTo(gameId)
                    .path("updateGame.game.description")
                    .entity(String.class)
                    .isEqualTo("Updated description")
                    .path("updateGame.game.sportType")
                    .entity(String.class)
                    .isEqualTo("BASKETBALL")
                    .path("updateGame.game.gameStatus")
                    .entity(String.class)
                    .isEqualTo("SCHEDULED");
        }

        @Test
        void updateGame_explicitNullLocation_clearsIt_andChangesTheGameOnce() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);
            String gameId = createBasketballGameAndGetId(tester);
            updateLocation(tester, gameId, """
                            { name: "Rec Center",
                              address: { street: "1 Clear St", city: "Test City", postalCode: "12345", country: "US" } }
                            """)
                    .path("updateGame.game.location.name")
                    .entity(String.class)
                    .isEqualTo("Rec Center")
                    .path("updateGame.game.revision")
                    .entity(Long.class)
                    .isEqualTo(1L);

            for (int call = 0; call < 2; call++) {
                updateLocation(tester, gameId, "null")
                        .path("updateGame.game.location")
                        .valueIsNull()
                        .path("updateGame.game.revision")
                        .entity(Long.class)
                        .isEqualTo(2L);
            }
        }

        private GraphQlTester.Response updateLocation(HttpGraphQlTester tester, String gameId, String location) {
            return tester.document("""
                            mutation {
                              updateGame(input: { id: %s, location: %s }) {
                                ... on UpdateGameResponse { game { revision location { name } } }
                              }
                            }
                            """.formatted(gameId, location)).execute();
        }

        @Test
        void clearingThePeriods_isSaved_andTheOtherSettingsStay() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);
            String gameId = createBasketballGameAndGetId(tester);

            updateBasketballSettings(tester, gameId, "periods: 4");
            assertThat(storedBasketballSettings(gameId)).containsEntry("periods", 4);
            long revision = gameRevision(tester, gameId);

            updateBasketballSettings(tester, gameId, "format: THREE_ON_THREE");
            assertThat(storedBasketballSettings(gameId))
                    .containsEntry("periods", 4)
                    .containsEntry("format", "FIVE_ON_FIVE");
            assertThat(gameRevision(tester, gameId)).isEqualTo(revision);

            updateBasketballSettings(tester, gameId, "periods: null");
            assertThat(storedBasketballSettings(gameId))
                    .containsEntry("periods", null)
                    .containsEntry("format", "FIVE_ON_FIVE");
            assertThat(gameRevision(tester, gameId)).isGreaterThan(revision);
        }

        private void updateBasketballSettings(HttpGraphQlTester tester, String gameId, String settings) {
            tester.document("""
                            mutation {
                              updateGame(input: { id: %s, metadata: { basketball: { %s } } }) { __typename }
                            }
                            """.formatted(gameId, settings))
                    .execute()
                    .path("updateGame.__typename")
                    .entity(String.class)
                    .isEqualTo("UpdateGameResponse");
        }

        private Map<String, Object> storedBasketballSettings(String gameId) {
            return jdbcTemplate.queryForMap(
                    "select format, periods from basketball_game_metadata where game_id = ?", Long.valueOf(gameId));
        }

        @Test
        void updateGame_explicitNullLocalStart_isRefusedAndChangesNothing() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);
            String gameId = createBasketballGameAndGetId(tester);

            tester.document("""
                            mutation {
                              updateGame(input: { id: %s, localStart: null }) { __typename }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("updateGame.__typename")
                    .entity(String.class)
                    .isEqualTo("RefusedError");

            tester.document("""
                            query { game(id: %s) { startDate } }
                            """.formatted(gameId))
                    .execute()
                    .path("game.startDate")
                    .entity(String.class)
                    .satisfies(startDate -> assertThat(startDate).contains("2026-04-01"));
        }
    }

    @Nested
    class DeleteGame {

        private static final String USER_ID = "integ-game-delete";

        @Test
        void deleteGame_removesGame() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            String gameId = createBasketballGameAndGetId(tester);

            tester.document("""
                            mutation {
                              deleteGame(input: { id: %s }) {
                                ... on DeleteGameResponse {
                                  id
                                }
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("deleteGame.id")
                    .entity(String.class)
                    .isEqualTo(gameId);

            queryGameAndExpectNotFound(tester, gameId);
        }
    }

    @Nested
    class Lifecycle {

        private static final String USER_ID = "integ-game-lifecycle";

        @Test
        void fullLifecycle_scheduledToCompleteToFinalized() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-full");

            String gameId = createBasketballGameAndGetId(tester);

            tester.document("""
                            mutation {
                              startGame(input: { id: %s }) {
                                ... on StartGameResponse {
                                  game {
                                    id
                                    gameStatus
                                  }
                                }
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("startGame.game.id")
                    .entity(String.class)
                    .isEqualTo(gameId)
                    .path("startGame.game.gameStatus")
                    .entity(String.class)
                    .isEqualTo("IN_PROGRESS");

            tester.document("""
                            mutation {
                              endGame(input: { id: %s }) {
                                ... on EndGameResponse {
                                  game {
                                    id
                                    gameStatus
                                  }
                                }
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("endGame.game.id")
                    .entity(String.class)
                    .isEqualTo(gameId)
                    .path("endGame.game.gameStatus")
                    .entity(String.class)
                    .isEqualTo("COMPLETE");

            tester.document("""
                            mutation {
                              finalizeGameResults(input: { id: %s }) {
                                ... on FinalizeGameResultsResponse {
                                  game {
                                    id
                                    gameStatus
                                  }
                                }
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("finalizeGameResults.game.id")
                    .entity(String.class)
                    .isEqualTo(gameId)
                    .path("finalizeGameResults.game.gameStatus")
                    .entity(String.class)
                    .isEqualTo("FINALIZED");
        }

        @Test
        void startGame_whenAlreadyInProgress_isRefused() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-double-start");

            String gameId = createBasketballGameAndGetId(tester);
            startGame(tester, gameId);

            expectRefusedAndStatusKept(tester, "startGame", gameId, "IN_PROGRESS");
        }

        @Test
        void finalizeFromScheduled_isRefused() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-finalize-from-scheduled");

            String gameId = createBasketballGameAndGetId(tester);

            expectRefusedAndStatusKept(tester, "finalizeGameResults", gameId, "SCHEDULED");
        }

        @Test
        void finalizeFromInProgress_isRefused() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-finalize-from-inprogress");

            String gameId = createBasketballGameAndGetId(tester);
            startGame(tester, gameId);

            expectRefusedAndStatusKept(tester, "finalizeGameResults", gameId, "IN_PROGRESS");
        }

        private void expectRefusedAndStatusKept(
                HttpGraphQlTester tester, String mutation, String gameId, String expectedStatus) {
            tester.document("""
                            mutation { %s(input: { id: %s }) { __typename } }
                            """.formatted(mutation, gameId))
                    .execute()
                    .path(mutation + ".__typename")
                    .entity(String.class)
                    .isEqualTo("RefusedError");
            tester.document("""
                            query { game(id: %s) { gameStatus } }
                            """.formatted(gameId))
                    .execute()
                    .path("game.gameStatus")
                    .entity(String.class)
                    .isEqualTo(expectedStatus);
        }

        @Test
        void unfinalizeGameResults_afterFinalize_allowsReFinalization() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-unfinalize");

            String gameId = createBasketballGameAndGetId(tester);
            startGame(tester, gameId);
            endGame(tester, gameId);
            finalizeGameResults(tester, gameId);

            tester.document("""
                            mutation {
                              unfinalizeGameResults(input: { id: %s }) {
                                ... on UnfinalizeGameResultsResponse {
                                  game {
                                    id
                                    gameStatus
                                  }
                                }
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("unfinalizeGameResults.game.id")
                    .entity(String.class)
                    .isEqualTo(gameId)
                    .path("unfinalizeGameResults.game.gameStatus")
                    .entity(String.class)
                    .isEqualTo("COMPLETE");
        }
    }

    @Nested
    class FinalizationLockdown {

        private static final String OWNER_ID = "integ-game-lockdown-owner";
        private static final String PARTICIPANT_ID = "integ-game-lockdown-participant";

        @Test
        void selfJoin_blockedWhenFinalized() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID + "-join");
            HttpGraphQlTester participantTester = authenticatedTester(PARTICIPANT_ID + "-join");

            provisionUser(participantTester);
            Long participantUserId = getCurrentUserId(participantTester);

            String gameId = createTennisSinglesGameAndGetId(ownerTester);

            startGame(ownerTester, gameId);
            endGame(ownerTester, gameId);
            finalizeGameResults(ownerTester, gameId);

            assertRefusedError(participantTester
                    .document("""
                            mutation {
                              addGameParticipant(input: { individual: {
                                gameId: %s,
                                userId: %s
                              }}) { __typename }
                            }
                            """.formatted(gameId, participantUserId))
                    .execute());
        }

        @Test
        void selfRemove_blockedWhenFinalized() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID + "-remove");
            HttpGraphQlTester participantTester = authenticatedTester(PARTICIPANT_ID + "-remove");

            provisionUser(participantTester);
            Long participantUserId = getCurrentUserId(participantTester);

            String gameId = createTennisSinglesGameAndGetId(ownerTester);

            String participantId = participantTester
                    .document("""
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
                            """.formatted(gameId, participantUserId))
                    .execute()
                    .path("addGameParticipant.participant.id")
                    .entity(String.class)
                    .get();

            startGame(ownerTester, gameId);
            endGame(ownerTester, gameId);
            finalizeGameResults(ownerTester, gameId);

            assertRefusedError(
                    participantTester.document("""
                            mutation {
                              removeGameParticipant(input: { individual: { id: %s } }) { __typename }
                            }
                            """.formatted(participantId)).execute());
        }
    }

    @Nested
    class ManagerOnlyStatEntry {

        private static final String OWNER_ID = "integ-game-manageronly-owner";
        private static final String PARTICIPANT_ID = "integ-game-manageronly-participant";

        private record ManagerOnlyGameSetup(String gameId, Long participantUserId) {}

        private String createBasketballGameWithManagerOnlyStatEntry(HttpGraphQlTester tester) {
            return tester.document("""
                            mutation {
                              createGame(input: { basketball: {
                                requestId: "%s",
                                localStart: "2026-04-01T18:00", timeZone: "UTC",
                                metadata: { format: FIVE_ON_FIVE },
                                statEntryMode: MANAGER_ONLY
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

        private ManagerOnlyGameSetup setupManagerOnlyGameWithParticipant(String testSuffix) {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID + "-" + testSuffix);
            HttpGraphQlTester participantTester = authenticatedTester(PARTICIPANT_ID + "-" + testSuffix);

            provisionUser(participantTester);
            Long participantUserId = getCurrentUserId(participantTester);

            String gameId = createBasketballGameWithManagerOnlyStatEntry(ownerTester);

            String teamId = ownerTester
                    .document("""
                            mutation {
                              addGameParticipant(input: { teamInstance: {
                                requestId: "%s",
                                gameId: %s,
                                name: "Team A"
                              }}) {
                                ... on AddGameParticipantResponse {
                                  participant {
                                    ... on TeamInstance { id }
                                  }
                                }
                              }
                            }
                            """.formatted(UUID.randomUUID(), gameId))
                    .execute()
                    .path("addGameParticipant.participant.id")
                    .entity(String.class)
                    .get();

            ownerTester
                    .document("""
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
                            """.formatted(teamId, participantUserId))
                    .execute()
                    .path("addUserToTeamInstance.teamInstance.id")
                    .hasValue();

            startGame(ownerTester, gameId);

            return new ManagerOnlyGameSetup(gameId, participantUserId);
        }

        @Test
        void managerOnly_blocksParticipantStatEntry() {
            ManagerOnlyGameSetup setup = setupManagerOnlyGameWithParticipant("blocks");
            HttpGraphQlTester participantTester = authenticatedTester(PARTICIPANT_ID + "-blocks");

            assertRefusedError(save(
                    participantTester,
                    StatsMutation.BASKETBALL,
                    setup.gameId(),
                    "id",
                    row(setup.participantUserId(), "assists: 5, twoPointersMade: 3, twoPointersAttempted: 6")));
        }

        @Test
        void managerOnly_allowsManagerStatEntry() {
            ManagerOnlyGameSetup setup = setupManagerOnlyGameWithParticipant("allows");
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID + "-allows");

            assertAssistsSaved(
                    save(
                            ownerTester,
                            StatsMutation.BASKETBALL,
                            setup.gameId(),
                            "id assists",
                            row(setup.participantUserId(), "assists: 7, twoPointersMade: 4, twoPointersAttempted: 8")),
                    7);
        }
    }
}
