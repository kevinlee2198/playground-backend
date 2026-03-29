package com.wilton.playground.integration;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class StatisticGameVisibilityIntegrationTest extends AbstractIntegrationTest {

    private static final String OWNER_ID = "integ-stat-vis-owner";
    private static final String OUTSIDER_ID = "integ-stat-vis-outsider";

    private String createBasketballGame(HttpGraphQlTester tester, String visibility) {
        String visibilityClause = visibility != null ? ", visibility: " + visibility : "";
        return tester.document("""
                        mutation {
                          createGame(input: { basketball: {
                            startDate: "2026-04-01T18:00:00Z",
                            metadata: { format: FIVE_ON_FIVE }%s
                          }}) {
                            ... on CreateGameResponse {
                              game { id }
                            }
                          }
                        }
                        """.formatted(visibilityClause))
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    private String addTeamAndGetId(HttpGraphQlTester tester, String gameId, String name) {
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

    private void addPlayerToTeam(HttpGraphQlTester tester, String teamId, String playerId) {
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
                        """.formatted(teamId, playerId))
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

    private void saveBoxScore(HttpGraphQlTester tester, String gameId, String playerId) {
        tester.document("""
                        mutation {
                          saveBasketballBoxScore(input: {
                            playerId: %s,
                            gameId: %s,
                            assists: 10,
                            twoPointersMade: 5,
                            twoPointersAttempted: 10
                          }) {
                            ... on SaveBasketballBoxScoreResponse {
                              basketballBoxScore { id }
                            }
                          }
                        }
                        """.formatted(playerId, gameId))
                .execute()
                .path("saveBasketballBoxScore.basketballBoxScore.id")
                .hasValue();
    }

    private String setupPrivateGameWithBoxScore(HttpGraphQlTester ownerTester) {
        String playerId = getPlayerIdForUser(ownerTester);
        String gameId = createBasketballGame(ownerTester, "PRIVATE");
        String teamId = addTeamAndGetId(ownerTester, gameId, "Team A");
        addPlayerToTeam(ownerTester, teamId, playerId);
        startGame(ownerTester, gameId);
        saveBoxScore(ownerTester, gameId, playerId);
        return gameId;
    }

    @Nested
    class QueryByGameIds {

        @Test
        void outsider_cannotSeeStatsForPrivateGame() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID);
            HttpGraphQlTester outsiderTester = authenticatedTester(OUTSIDER_ID);
            provisionUser(ownerTester);
            provisionUser(outsiderTester);

            String privateGameId = setupPrivateGameWithBoxScore(ownerTester);

            outsiderTester
                    .document("""
                            query {
                              basketballBoxScores(
                                input: { gameIds: [%s] }
                                first: 10
                              ) {
                                edges {
                                  node { id assists }
                                }
                              }
                            }
                            """.formatted(privateGameId))
                    .execute()
                    .path("basketballBoxScores.edges")
                    .entityList(Object.class)
                    .hasSize(0);
        }

        @Test
        void owner_canSeeStatsForOwnPrivateGame() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID + "-own");
            provisionUser(ownerTester);

            String privateGameId = setupPrivateGameWithBoxScore(ownerTester);

            ownerTester
                    .document("""
                            query {
                              basketballBoxScores(
                                input: { gameIds: [%s] }
                                first: 10
                              ) {
                                edges {
                                  node { id assists }
                                }
                              }
                            }
                            """.formatted(privateGameId))
                    .execute()
                    .path("basketballBoxScores.edges")
                    .entityList(Object.class)
                    .hasSize(1);
        }
    }

    @Nested
    class QueryByPlayerIds {

        /**
         * Creates one public game and one private game, each with a box score for the owner's player.
         * Returns the owner's player ID.
         */
        private String setupPublicAndPrivateGamesWithBoxScores(HttpGraphQlTester ownerTester) {
            String playerId = getPlayerIdForUser(ownerTester);

            String publicGameId = createBasketballGame(ownerTester, null);
            String publicTeamId = addTeamAndGetId(ownerTester, publicGameId, "Public Team");
            addPlayerToTeam(ownerTester, publicTeamId, playerId);
            startGame(ownerTester, publicGameId);
            saveBoxScore(ownerTester, publicGameId, playerId);

            setupPrivateGameWithBoxScore(ownerTester);

            return playerId;
        }

        @Test
        void outsider_cannotSeePrivateGameStats_whenQueryingByPlayerId() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID + "-player-filter");
            HttpGraphQlTester outsiderTester = authenticatedTester(OUTSIDER_ID + "-player-filter");
            provisionUser(ownerTester);
            provisionUser(outsiderTester);

            String playerId = setupPublicAndPrivateGamesWithBoxScores(ownerTester);

            outsiderTester
                    .document("""
                            query {
                              basketballBoxScores(
                                input: { playerIds: [%s] }
                                first: 10
                              ) {
                                edges {
                                  node { id assists }
                                }
                              }
                            }
                            """.formatted(playerId))
                    .execute()
                    .path("basketballBoxScores.edges")
                    .entityList(Object.class)
                    .hasSize(1);
        }

        @Test
        void owner_seesBothPublicAndPrivateStats_whenQueryingByPlayerId() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID + "-both");
            provisionUser(ownerTester);

            String playerId = setupPublicAndPrivateGamesWithBoxScores(ownerTester);

            ownerTester
                    .document("""
                            query {
                              basketballBoxScores(
                                input: { playerIds: [%s] }
                                first: 10
                              ) {
                                edges {
                                  node { id assists }
                                }
                              }
                            }
                            """.formatted(playerId))
                    .execute()
                    .path("basketballBoxScores.edges")
                    .entityList(Object.class)
                    .hasSize(2);
        }
    }
}
