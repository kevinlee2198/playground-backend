package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class GameListBlockingIntegrationTest extends AbstractIntegrationTest {

    private record Account(HttpGraphQlTester tester, Long id) {}

    private static final String DISCOVER = "";
    private static final String MY_GAMES = "myGames: true";

    private Account owner;
    private Account viewer;
    private String byViewer;
    private String teamGameId;
    private String singlesGameId;
    private String notPlayedGameId;
    private String editedGameId;

    @BeforeEach
    void createTheOwnersGames() {
        owner = account("glb-owner");
        viewer = account("glb-viewer");
        byViewer = "userId: %d".formatted(viewer.id());
        teamGameId = basketballGameWithTeam(viewer);
        singlesGameId = tennisGameWith(viewer);
        notPlayedGameId = tennisGameWith(owner);
        editedGameId = tennisGameWithEditor(viewer);
    }

    @Test
    void viewerBlocksOwner_teamGameTheViewerPlaysIn_staysInEveryList() {
        block(viewer, owner);

        assertInEveryListOfTheViewer(teamGameId);
    }

    @Test
    void ownerBlocksViewer_teamGameTheViewerPlaysIn_staysInEveryList() {
        block(owner, viewer);

        assertInEveryListOfTheViewer(teamGameId);
    }

    @Test
    void viewerBlocksOwner_singlesGameTheViewerPlaysIn_staysInEveryList() {
        block(viewer, owner);

        assertInEveryListOfTheViewer(singlesGameId);
    }

    @Test
    void ownerBlocksViewer_singlesGameTheViewerPlaysIn_staysInEveryList() {
        block(owner, viewer);

        assertInEveryListOfTheViewer(singlesGameId);
    }

    @Test
    void blockedOwnersGameTheViewerDoesNotPlayIn_hiddenFromDiscover_whileViewerPlaysInAnother() {
        assertThat(listedGameIds(viewer, DISCOVER)).contains(notPlayedGameId, teamGameId);

        block(viewer, owner);

        List<String> discover = listedGameIds(viewer, DISCOVER);
        assertThat(discover).contains(teamGameId);
        assertThat(discover).doesNotContain(notPlayedGameId);
    }

    @Test
    void editorButNotPlayer_onBlockedOwnersGame_hiddenFromMyGames() {
        assertThat(listedGameIds(viewer, MY_GAMES)).contains(editedGameId);

        block(viewer, owner);

        List<String> myGames = listedGameIds(viewer, MY_GAMES);
        assertThat(myGames).contains(teamGameId, singlesGameId);
        assertThat(myGames).doesNotContain(editedGameId);
    }

    @Test
    void thirdParty_seesTheViewersProfileListUnchanged() {
        Account thirdParty = account("glb-third-party");
        block(viewer, owner);

        assertThat(listedGameIds(thirdParty, byViewer)).containsExactlyInAnyOrder(teamGameId, singlesGameId);
    }

    @Test
    void ownerBlocksViewer_ownersProfileList_leavesOutTheirGamesTheViewerDoesNotPlayIn() {
        String sharedGameId = tennisGameWith(owner, viewer);
        String byOwner = "userId: %d".formatted(owner.id());
        assertThat(listedGameIds(viewer, byOwner)).containsExactlyInAnyOrder(notPlayedGameId, sharedGameId);

        block(owner, viewer);

        assertThat(listedGameIds(viewer, byOwner)).containsExactly(sharedGameId);
    }

    private void assertInEveryListOfTheViewer(String gameId) {
        assertThat(listedGameIds(viewer, MY_GAMES)).contains(gameId);
        assertThat(listedGameIds(viewer, byViewer)).contains(gameId);
        List<String> discover = listedGameIds(viewer, DISCOVER);
        assertThat(discover).contains(gameId);
        assertThat(discover).doesNotContain(notPlayedGameId);
    }

    private Account account(String sub) {
        HttpGraphQlTester tester = authenticatedTester(sub);
        return new Account(tester, getCurrentUserId(tester));
    }

    private static void block(Account blocker, Account blocked) {
        blocker.tester()
                .document("mutation { blockUser(input: { userId: %d }) { __typename } }".formatted(blocked.id()))
                .execute()
                .path("blockUser.__typename")
                .entity(String.class)
                .isEqualTo("BlockUserResponse");
    }

    private String basketballGameWithTeam(Account player) {
        String gameId = createGame("""
                basketball: {
                  requestId: "%s",
                  startDate: "2026-04-01T18:00:00Z", metadata: { format: FIVE_ON_FIVE }, visibility: PUBLIC
                }
                """.formatted(UUID.randomUUID()));
        owner.tester()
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

    private String tennisGameWith(Account... players) {
        String gameId = createTennisSinglesGameAndGetId(owner.tester());
        String userIds =
                Arrays.stream(players).map(player -> player.id().toString()).collect(Collectors.joining(", "));
        owner.tester()
                .document("""
                        mutation {
                          addGameParticipants(input: { individuals: { gameId: %s, userIds: [%s] } }) { __typename }
                        }
                        """.formatted(gameId, userIds))
                .execute()
                .path("addGameParticipants.__typename")
                .entity(String.class)
                .isEqualTo("AddGameParticipantsResponse");
        return gameId;
    }

    private String tennisGameWithEditor(Account editor) {
        String gameId = createTennisSinglesGameAndGetId(owner.tester());
        owner.tester()
                .document("mutation { addGameEditor(input: { gameId: %s, userId: %d }) { __typename } }"
                        .formatted(gameId, editor.id()))
                .execute()
                .path("addGameEditor.__typename")
                .entity(String.class)
                .isEqualTo("AddGameEditorResponse");
        return gameId;
    }

    private String createGame(String sportInput) {
        return owner.tester()
                .document("""
                        mutation {
                          createGame(input: { %s }) {
                            ... on CreateGameResponse { game { id } }
                          }
                        }
                        """.formatted(sportInput))
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    private static List<String> listedGameIds(Account reader, String filter) {
        GraphQlTester.Response response =
                reader.tester().document("""
                        query {
                          games(input: { %s }, first: 10) { edges { node { id } } }
                        }
                        """.formatted(filter)).execute();
        response.errors().verify();
        return response.path("games.edges[*].node.id").entityList(String.class).get();
    }
}
