package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.security.ShareTokens;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class StatisticGameVisibilityIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String OWNER_ID = "integ-stat-vis-owner";
    private static final String OUTSIDER_ID = "integ-stat-vis-outsider";
    private static final String BASKETBALL = "{ basketball: { format: FIVE_ON_FIVE } }";
    private static final String STATS = "basketballStats";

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

    @Nested
    class LoggedGames {

        private String loggedWithOwnStats(Account logger) {
            String gameId = loggedPublic(logger, BASKETBALL, named("Hoopers", me()), named("Rivals", guest("Ann")));
            saveStats(logger.tester(), gameId, logger.id().toString());
            return gameId;
        }

        private String plannedWithOwnStats(Account owner) {
            String gameId = createBasketballGame(owner.tester(), null);
            String teamId = addTeamAndGetId(owner.tester(), gameId, "Team A");
            addUserToTeam(owner.tester(), teamId, owner.id().toString());
            startGame(owner.tester(), gameId);
            saveStats(owner.tester(), gameId, owner.id().toString());
            return gameId;
        }

        @Test
        void stranger_byGameId_noToken_noRows() {
            Account logger = account("stat-link-nt-logger");
            Account stranger = account("stat-link-nt-stranger");
            String gameId = loggedWithOwnStats(logger);

            assertThat(statGameIds(stranger.tester(), STATS, List.of(gameId), null, null))
                    .isEmpty();
        }

        @Test
        void stranger_byGameId_withToken_rows_andGameResolves() {
            Account logger = account("stat-link-vt-logger");
            Account stranger = account("stat-link-vt-stranger");
            String gameId = loggedWithOwnStats(logger);
            String token = tokenOf(logger, gameId);

            Map<String, Object> response = stranger.tester()
                    .document("""
                            query($gameId: ID!, $token: String!) {
                              %s(input: { gameIds: [$gameId], shareTokens: [$token] }, first: 10) {
                                edges { node { game { id shareToken } } }
                              }
                            }
                            """.formatted(STATS))
                    .variable("gameId", gameId)
                    .variable("token", token)
                    .execute()
                    .returnResponse()
                    .toMap();

            assertThat(response.get("errors")).isNull();
            List<?> edges = (List<?>) map(map(response.get("data")).get(STATS)).get("edges");
            assertThat(edges).hasSize(1);
            Map<String, Object> game =
                    map(map(map(edges.getFirst()).get("node")).get("game"));
            assertThat(game.get("id")).isEqualTo(gameId);
            assertThat(token.equals(game.get("shareToken"))).isTrue();
        }

        @Test
        void stranger_byUserId_loggedGameRowsExcluded_plannedRowsKept() {
            Account logger = account("stat-link-user-logger");
            Account stranger = account("stat-link-user-stranger");
            loggedWithOwnStats(logger);
            String plannedId = plannedWithOwnStats(logger);

            assertThat(statGameIds(
                            stranger.tester(), STATS, null, List.of(logger.id().toString()), null))
                    .containsExactly(plannedId);
        }

        @Test
        void stranger_byUserId_withToken_includesOnlyThatGame() {
            Account logger = account("stat-link-user-vt-logger");
            Account stranger = account("stat-link-user-vt-stranger");
            String sharedId = loggedWithOwnStats(logger);
            loggedWithOwnStats(logger);
            String plannedId = plannedWithOwnStats(logger);

            assertThat(statGameIds(
                            stranger.tester(),
                            STATS,
                            null,
                            List.of(logger.id().toString()),
                            List.of(tokenOf(logger, sharedId))))
                    .containsExactlyInAnyOrder(sharedId, plannedId);
        }

        @Test
        void wrongToken_noRows_noError() {
            Account logger = account("stat-link-wt-logger");
            Account stranger = account("stat-link-wt-stranger");
            String gameId = loggedWithOwnStats(logger);
            String wrongToken = ShareTokens.newToken();
            assertThat(wrongToken.equals(tokenOf(logger, gameId))).isFalse();

            assertThat(statGameIds(stranger.tester(), STATS, List.of(gameId), null, List.of(wrongToken)))
                    .isEmpty();
        }

        @Test
        void stranger_privateLoggedGameToken_noRows() {
            Account logger = account("stat-link-priv-logger");
            Account stranger = account("stat-link-priv-stranger");
            String gameId = logBasketball(logger, named("Hoopers", me()), named("Rivals", guest("Ann")), false);
            saveStats(logger.tester(), gameId, logger.id().toString());

            assertThat(statGameIds(stranger.tester(), STATS, List.of(gameId), null, List.of(storedTokenOf(gameId))))
                    .isEmpty();
        }

        @Test
        void member_noToken_rows() {
            Account logger = account("stat-link-member-logger");
            String gameId = loggedWithOwnStats(logger);

            assertThat(statGameIds(logger.tester(), STATS, List.of(gameId), null, null))
                    .containsExactly(gameId);
        }
    }
}
