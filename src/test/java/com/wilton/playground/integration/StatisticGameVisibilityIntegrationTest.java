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

    private void addUserToTeam(HttpGraphQlTester tester, String teamId, String userId) {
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
                        """.formatted(teamId, userId))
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

    private void saveStats(HttpGraphQlTester tester, String gameId, String userId) {
        tester.document("""
                        mutation {
                          saveBasketballStats(input: {
                            userId: %s,
                            gameId: %s,
                            assists: 10,
                            twoPointersMade: 5,
                            twoPointersAttempted: 10
                          }) {
                            ... on SaveBasketballStatsResponse {
                              basketballStats { id }
                            }
                          }
                        }
                        """.formatted(userId, gameId))
                .execute()
                .path("saveBasketballStats.basketballStats.id")
                .hasValue();
    }

    private String setupPrivateGameWithStats(HttpGraphQlTester ownerTester) {
        String userId = getCurrentUserId(ownerTester).toString();
        String gameId = createBasketballGame(ownerTester, "PRIVATE");
        String teamId = addTeamAndGetId(ownerTester, gameId, "Team A");
        addUserToTeam(ownerTester, teamId, userId);
        startGame(ownerTester, gameId);
        saveStats(ownerTester, gameId, userId);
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

            String privateGameId = setupPrivateGameWithStats(ownerTester);

            outsiderTester
                    .document("""
                            query {
                              basketballStats(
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
                    .path("basketballStats.edges")
                    .entityList(Object.class)
                    .hasSize(0);
        }

        @Test
        void owner_canSeeStatsForOwnPrivateGame() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID + "-own");
            provisionUser(ownerTester);

            String privateGameId = setupPrivateGameWithStats(ownerTester);

            ownerTester
                    .document("""
                            query {
                              basketballStats(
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
                    .path("basketballStats.edges")
                    .entityList(Object.class)
                    .hasSize(1);
        }
    }

    @Nested
    class QueryByUserIds {

        /**
         * Creates one public game and one private game, each with stats for the owner.
         * Returns the owner's user ID.
         */
        private String setupPublicAndPrivateGamesWithStats(HttpGraphQlTester ownerTester) {
            String userId = getCurrentUserId(ownerTester).toString();

            String publicGameId = createBasketballGame(ownerTester, null);
            String publicTeamId = addTeamAndGetId(ownerTester, publicGameId, "Public Team");
            addUserToTeam(ownerTester, publicTeamId, userId);
            startGame(ownerTester, publicGameId);
            saveStats(ownerTester, publicGameId, userId);

            setupPrivateGameWithStats(ownerTester);

            return userId;
        }

        @Test
        void outsider_cannotSeePrivateGameStats_whenQueryingByUserId() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID + "-user-filter");
            HttpGraphQlTester outsiderTester = authenticatedTester(OUTSIDER_ID + "-user-filter");
            provisionUser(ownerTester);
            provisionUser(outsiderTester);

            String userId = setupPublicAndPrivateGamesWithStats(ownerTester);

            outsiderTester
                    .document("""
                            query {
                              basketballStats(
                                input: { userIds: [%s] }
                                first: 10
                              ) {
                                edges {
                                  node { id assists }
                                }
                              }
                            }
                            """.formatted(userId))
                    .execute()
                    .path("basketballStats.edges")
                    .entityList(Object.class)
                    .hasSize(1);
        }

        @Test
        void owner_seesBothPublicAndPrivateStats_whenQueryingByUserId() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID + "-both");
            provisionUser(ownerTester);

            String userId = setupPublicAndPrivateGamesWithStats(ownerTester);

            ownerTester
                    .document("""
                            query {
                              basketballStats(
                                input: { userIds: [%s] }
                                first: 10
                              ) {
                                edges {
                                  node { id assists }
                                }
                              }
                            }
                            """.formatted(userId))
                    .execute()
                    .path("basketballStats.edges")
                    .entityList(Object.class)
                    .hasSize(2);
        }
    }
}
