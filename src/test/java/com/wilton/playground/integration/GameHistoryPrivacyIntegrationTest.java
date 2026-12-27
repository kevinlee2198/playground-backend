package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.ResponseError;
import org.springframework.graphql.execution.ErrorType;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;

class GameHistoryPrivacyIntegrationTest extends AbstractIntegrationTest {

    private record Account(HttpGraphQlTester tester, Long id, String username) {}

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Nested
    class GameHistoryVisibleField {

        private Account owner;
        private Account viewer;

        @BeforeEach
        void provisionAccounts() {
            owner = account("ghp-owner");
            viewer = account("ghp-viewer");
        }

        @Test
        void self_alwaysTrue_evenPrivateWithHistoryOff() {
            setPrivate(owner);
            setShowGameHistory(owner, false);

            assertThat(gameHistoryVisible(owner.tester(), owner.username())).isTrue();
        }

        @Test
        void publicHistoryOn_trueForViewerAndAnonymous() {
            assertThat(gameHistoryVisible(viewer.tester(), owner.username())).isTrue();
            assertThat(gameHistoryVisible(graphQlTester, owner.username())).isTrue();
        }

        @Test
        void private_trueForFollower_falseForNonFollowerAndAnonymous() {
            Account follower = account("ghp-follower");
            followUser(follower.tester(), owner.id());
            setPrivate(owner);

            assertThat(gameHistoryVisible(follower.tester(), owner.username())).isTrue();
            assertThat(gameHistoryVisible(viewer.tester(), owner.username())).isFalse();
            assertThat(gameHistoryVisible(graphQlTester, owner.username())).isFalse();
        }

        @Test
        void private_pendingFollowRequest_isFalse() {
            setPrivate(owner);
            sendFollowRequest(viewer, owner);

            assertThat(gameHistoryVisible(viewer.tester(), owner.username())).isFalse();
        }

        @Test
        void historyOff_falseForViewerFollowerAndAnonymous_onPublicAndPrivate() {
            Account follower = account("ghp-follower");
            followUser(follower.tester(), owner.id());
            setShowGameHistory(owner, false);

            assertThat(gameHistoryVisible(viewer.tester(), owner.username())).isFalse();
            assertThat(gameHistoryVisible(follower.tester(), owner.username())).isFalse();
            assertThat(gameHistoryVisible(graphQlTester, owner.username())).isFalse();

            setPrivate(owner);

            assertThat(gameHistoryVisible(viewer.tester(), owner.username())).isFalse();
            assertThat(gameHistoryVisible(follower.tester(), owner.username())).isFalse();
            assertThat(gameHistoryVisible(graphQlTester, owner.username())).isFalse();
        }

        @Test
        void noPreferencesRow_trueForViewerAndAnonymous_viaSearchUsers() {
            deletePreferencesRow(owner);

            assertThat(gameHistoryVisibleViaSearch(viewer.tester(), owner.username()))
                    .isTrue();
            assertThat(gameHistoryVisibleViaSearch(graphQlTester, owner.username()))
                    .isTrue();
        }

        @Test
        void acrossABlock_readThroughARoster_isAHiddenUser() {
            Account organizer = account("ghp-organizer");
            String gameId = tennisGame(organizer, owner, viewer);

            assertThat(gameHistoryVisibleOnRoster(viewer.tester(), gameId, owner))
                    .isTrue();

            block(viewer, owner);
            viewer.tester()
                    .document("""
                            query {
                              user(input: { username: "%s" }) { id }
                            }
                            """.formatted(owner.username()))
                    .execute()
                    .errors()
                    .satisfy(errors -> assertThat(errors)
                            .singleElement()
                            .extracting(ResponseError::getErrorType)
                            .isEqualTo(ErrorType.NOT_FOUND))
                    .path("user")
                    .valueIsNull();

            List<Map<String, Object>> sides = singlesSides(viewer.tester(), gameId);
            assertThat(sides.stream().map(side -> side.get("__typename")).toList())
                    .as("singles side types")
                    .containsExactlyInAnyOrder("User", "HiddenUser");

            setShowGameHistory(owner, false);

            assertThat(gameHistoryVisibleOnRoster(organizer.tester(), gameId, owner))
                    .isFalse();
        }
    }

    @Nested
    class ProfileGameList {

        private Account player;
        private Account viewer;
        private String tennisGameId;
        private String basketballGameId;
        private String byPlayer;

        @BeforeEach
        void createPlayerGames() {
            player = account("ghp-player");
            viewer = account("ghp-viewer");
            tennisGameId = tennisGameWith(player);
            basketballGameId = basketballGameWith(player);
            byPlayer = "userId: %d".formatted(player.id());
        }

        @Test
        void self_listsBoth_evenPrivateWithHistoryOff() {
            setPrivate(player);
            setShowGameHistory(player, false);

            assertThat(listedGameIds(player.tester(), byPlayer))
                    .containsExactlyInAnyOrder(tennisGameId, basketballGameId);
        }

        @Test
        void publicHistoryOn_listsBoth_toViewerAndAnonymous() {
            assertThat(listedGameIds(viewer.tester(), byPlayer))
                    .containsExactlyInAnyOrder(tennisGameId, basketballGameId);
            assertThat(listedGameIds(graphQlTester, byPlayer))
                    .containsExactlyInAnyOrder(tennisGameId, basketballGameId);
        }

        @Test
        void private_listsBothToFollower_emptyToNonFollowerAndAnonymous() {
            Account follower = account("ghp-follower");
            followUser(follower.tester(), player.id());
            setPrivate(player);

            assertThat(listedGameIds(follower.tester(), byPlayer))
                    .containsExactlyInAnyOrder(tennisGameId, basketballGameId);
            assertThat(listedGameIds(viewer.tester(), byPlayer)).isEmpty();
            assertThat(listedGameIds(graphQlTester, byPlayer)).isEmpty();
        }

        @Test
        void historyOff_public_emptyToViewerFollowerAndAnonymous() {
            Account follower = account("ghp-follower");
            followUser(follower.tester(), player.id());
            setShowGameHistory(player, false);

            assertThat(listedGameIds(viewer.tester(), byPlayer)).isEmpty();
            assertThat(listedGameIds(follower.tester(), byPlayer)).isEmpty();
            assertThat(listedGameIds(graphQlTester, byPlayer)).isEmpty();
        }

        @Test
        void historyOff_private_emptyToFollower() {
            Account follower = account("ghp-follower");
            followUser(follower.tester(), player.id());
            setPrivate(player);
            setShowGameHistory(player, false);

            assertThat(listedGameIds(follower.tester(), byPlayer)).isEmpty();
        }

        @Test
        void noPreferencesRow_listsBoth_toViewerAndAnonymous() {
            deletePreferencesRow(player);

            assertThat(listedGameIds(viewer.tester(), byPlayer))
                    .containsExactlyInAnyOrder(tennisGameId, basketballGameId);
            assertThat(listedGameIds(graphQlTester, byPlayer))
                    .containsExactlyInAnyOrder(tennisGameId, basketballGameId);
        }

        @Test
        void private_pendingFollowRequest_emptyToTheRequester() {
            setPrivate(player);
            sendFollowRequest(viewer, player);

            assertThat(listedGameIds(viewer.tester(), byPlayer)).isEmpty();
        }

        @Test
        void combinedWithSportType_private_emptyToNonFollower_oneToFollower() {
            Account follower = account("ghp-follower");
            followUser(follower.tester(), player.id());
            setPrivate(player);
            String tennisByPlayer = byPlayer + ", sportType: TENNIS";

            assertThat(listedGameIds(viewer.tester(), tennisByPlayer)).isEmpty();
            assertThat(listedGameIds(follower.tester(), tennisByPlayer)).containsExactly(tennisGameId);
        }

        @Test
        void combinedWithMyGames_historyOff_emptyEvenForACoPlayer() {
            String sharedGameId = tennisGame(player, player, viewer);
            String mineByPlayer = byPlayer + ", myGames: true";
            assertThat(listedGameIds(viewer.tester(), mineByPlayer)).containsExactly(sharedGameId);

            setShowGameHistory(player, false);

            assertThat(listedGameIds(viewer.tester(), mineByPlayer)).isEmpty();
        }

        @Test
        void unknownUserId_returnsEmpty_noError() {
            String byUnknown = "userId: %d".formatted(player.id() + 1_000_000);

            assertThat(listedGameIds(viewer.tester(), byUnknown)).isEmpty();
            assertThat(listedGameIds(graphQlTester, byUnknown)).isEmpty();
        }

        @Test
        void cursorFromAVisiblePage_afterHistoryTurnedOff_returnsEmpty() {
            GraphQlTester.Response firstPage = gamesPage(viewer.tester(), byPlayer, "first: 1");
            firstPage.path("games.pageInfo.hasNextPage").entity(Boolean.class).isEqualTo(true);
            String endCursor = firstPage
                    .path("games.pageInfo.endCursor")
                    .entity(String.class)
                    .get();

            setShowGameHistory(player, false);

            GraphQlTester.Response secondPage =
                    gamesPage(viewer.tester(), byPlayer, "first: 1, after: \"%s\"".formatted(endCursor));
            assertThat(gameIds(secondPage)).isEmpty();
        }

        @Test
        void hiddenAndNoGames_lookTheSame() {
            Account noGames = account("ghp-no-games");
            setShowGameHistory(player, false);

            GraphQlTester.Response hidden = gamesPage(viewer.tester(), byPlayer, "first: 10");
            GraphQlTester.Response empty =
                    gamesPage(viewer.tester(), "userId: %d".formatted(noGames.id()), "first: 10");

            assertThat(hidden.path("games").entity(Map.class).get())
                    .isEqualTo(empty.path("games").entity(Map.class).get());
            assertThat(hidden.path("games.edges").entityList(Object.class).get())
                    .isEmpty();
            hidden.path("games.pageInfo.hasNextPage").entity(Boolean.class).isEqualTo(false);
        }
    }

    private Account account(String sub) {
        HttpGraphQlTester tester = authenticatedTester(sub);
        return new Account(tester, getCurrentUserId(tester), sub);
    }

    private void setPrivate(Account account) {
        account.tester()
                .document("""
                        mutation {
                          updateUserPreferences(input: { profileVisibility: PRIVATE }) {
                            ... on UpdateUserPreferencesResponse { preferences { profileVisibility } }
                          }
                        }
                        """)
                .execute()
                .path("updateUserPreferences.preferences.profileVisibility")
                .entity(String.class)
                .isEqualTo("PRIVATE");
    }

    private void setShowGameHistory(Account account, boolean showGameHistory) {
        account.tester()
                .document("""
                        mutation {
                          updateUserPreferences(input: { showGameHistory: %s }) {
                            ... on UpdateUserPreferencesResponse { preferences { showGameHistory } }
                          }
                        }
                        """.formatted(showGameHistory))
                .execute()
                .path("updateUserPreferences.preferences.showGameHistory")
                .entity(Boolean.class)
                .isEqualTo(showGameHistory);
    }

    private void deletePreferencesRow(Account account) {
        assertThat(jdbcTemplate.update("DELETE FROM user_preferences WHERE user_id = ?", account.id()))
                .isEqualTo(1);
    }

    private static void sendFollowRequest(Account requester, Account target) {
        requester
                .tester()
                .document("""
                        mutation {
                          followUser(input: { userId: %d }) { __typename }
                        }
                        """.formatted(target.id()))
                .execute()
                .path("followUser.__typename")
                .entity(String.class)
                .isEqualTo("FollowRequestSentResponse");
    }

    private static void block(Account blocker, Account blocked) {
        blocker.tester()
                .document("mutation { blockUser(input: { userId: %d }) { __typename } }".formatted(blocked.id()))
                .execute()
                .path("blockUser.__typename")
                .entity(String.class)
                .isEqualTo("BlockUserResponse");
    }

    private String tennisGameWith(Account player) {
        return tennisGame(player, player);
    }

    private String tennisGame(Account owner, Account... players) {
        String gameId = createTennisSinglesGameAndGetId(owner.tester());
        for (Account player : players) {
            owner.tester()
                    .document("""
                            mutation {
                              addGameParticipant(input: { individual: { gameId: %s, userId: %s } }) { __typename }
                            }
                            """.formatted(gameId, player.id()))
                    .execute()
                    .path("addGameParticipant.__typename")
                    .entity(String.class)
                    .isEqualTo("AddGameParticipantResponse");
        }
        return gameId;
    }

    private String basketballGameWith(Account player) {
        String gameId = player.tester()
                .document("""
                        mutation {
                          createGame(input: {
                            requestId: "%s", sport: { basketball: { format: FIVE_ON_FIVE } },
                            localStart: "2026-04-01T18:00", timeZone: "UTC", visibility: PUBLIC
                          }) {
                            ... on CreateGameResponse { game { id } }
                          }
                        }
                        """.formatted(UUID.randomUUID()))
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
        player.tester()
                .document("""
                        mutation {
                          addGameParticipant(input: { teamInstance: {
                            requestId: "%s", gameId: %s, name: "Team", userIds: [%d]
                          } }) {
                            __typename
                          }
                        }
                        """.formatted(UUID.randomUUID(), gameId, player.id()))
                .execute()
                .path("addGameParticipant.__typename")
                .entity(String.class)
                .isEqualTo("AddGameParticipantResponse");
        return gameId;
    }

    private Boolean gameHistoryVisible(HttpGraphQlTester viewer, String username) {
        return viewer.document("""
                        query {
                          user(input: { username: "%s" }) { gameHistoryVisible }
                        }
                        """.formatted(username))
                .execute()
                .path("user.gameHistoryVisible")
                .entity(Boolean.class)
                .get();
    }

    private Boolean gameHistoryVisibleViaSearch(HttpGraphQlTester viewer, String username) {
        GraphQlTester.Response response =
                viewer.document("""
                        query {
                          searchUsers(input: { query: "%s" }, first: 10) {
                            edges { node { username gameHistoryVisible } }
                          }
                        }
                        """.formatted(username)).execute();
        List<String> usernames = response.path("searchUsers.edges[*].node.username")
                .entityList(String.class)
                .get();
        List<Boolean> visible = response.path("searchUsers.edges[*].node.gameHistoryVisible")
                .entityList(Boolean.class)
                .get();
        assertThat(usernames).contains(username);
        return visible.get(usernames.indexOf(username));
    }

    private static GraphQlTester.Response gamesPage(HttpGraphQlTester reader, String filter, String paging) {
        GraphQlTester.Response response =
                reader.document("""
                        query {
                          games(input: { %s }, %s) {
                            edges { node { id } }
                            pageInfo { hasNextPage hasPreviousPage startCursor endCursor }
                          }
                        }
                        """.formatted(filter, paging)).execute();
        response.errors().verify();
        return response;
    }

    private static List<String> listedGameIds(HttpGraphQlTester reader, String filter) {
        return gameIds(gamesPage(reader, filter, "first: 10"));
    }

    private static List<String> gameIds(GraphQlTester.Response gamesPage) {
        return gamesPage.path("games.edges[*].node.id").entityList(String.class).get();
    }

    private static List<Map<String, Object>> singlesSides(HttpGraphQlTester reader, String gameId) {
        return reader.document("""
                        query {
                          game(id: %s) {
                            participants(first: 10) {
                              edges { node { ... on IndividualParticipant {
                                participant { __typename ... on User { id gameHistoryVisible } }
                              } } }
                            }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("game.participants.edges[*].node.participant")
                .entityList(new ParameterizedTypeReference<Map<String, Object>>() {})
                .get();
    }

    private static Boolean gameHistoryVisibleOnRoster(HttpGraphQlTester reader, String gameId, Account player) {
        GraphQlTester.Response response = reader.document("""
                        query {
                          game(id: %s) {
                            participants(first: 10) {
                              edges { node { ... on IndividualParticipant {
                                participant { ... on User { id gameHistoryVisible } }
                              } } }
                            }
                          }
                        }
                        """.formatted(gameId)).execute();
        List<String> ids = response.path("game.participants.edges[*].node.participant.id")
                .entityList(String.class)
                .get();
        List<Boolean> visible = response.path("game.participants.edges[*].node.participant.gameHistoryVisible")
                .entityList(Boolean.class)
                .get();
        assertThat(ids).contains(player.id().toString());
        return visible.get(ids.indexOf(player.id().toString()));
    }
}
