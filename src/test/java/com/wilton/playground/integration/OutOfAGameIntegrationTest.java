package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.GraphQlTester;

class OutOfAGameIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String MY_GAMES = "myGames: true";
    private static final String DISCOVER = "";

    private Account owner;
    private Account player;
    private String gameId;

    @BeforeEach
    void bothPlay() {
        owner = account("out-owner");
        player = account("out-player");
        gameId = startedGame(owner, "basketball", "format: FIVE_ON_FIVE", owner, player);
    }

    @Test
    void theGameLeavesThePlayersListsAndFeed_andTheTeam() {
        assertThat(listed(player, MY_GAMES)).containsExactly(gameId);
        assertThat(listed(owner, "userId: " + player.id())).containsExactly(gameId);
        assertThat(feed(player)).containsExactly(gameId);
        assertThat(peopleInTheGame(owner)).containsExactlyInAnyOrder(owner.id(), player.id());

        sayOut(player);

        assertThat(listed(player, MY_GAMES)).isEmpty();
        assertThat(listed(owner, "userId: " + player.id())).isEmpty();
        assertThat(feed(player)).isEmpty();
        assertThat(peopleInTheGame(owner)).containsExactly(owner.id());
    }

    @Test
    void theGameLeavesTheFeedOfTheirFollowers() {
        Account follower = account("out-follower");
        followUser(follower.tester(), player.id());
        assertThat(feed(follower)).containsExactly(gameId);
        assertThat(followedPlayers(follower)).containsExactly(player.id());

        sayOut(player);

        assertThat(feed(follower)).isEmpty();
        assertThat(followedPlayers(follower)).isEmpty();
    }

    @Test
    void thePlayerMayDoNothingThatNeedsPlaying() {
        assertThat(may(player, "LEAVE")).isTrue();
        assertThat(may(player, "ADD_MEDIA")).isTrue();
        assertThat(may(player, "ENTER_OWN_STATS")).isTrue();

        sayOut(player);

        assertThat(may(player, "LEAVE")).isFalse();
        assertThat(may(player, "ADD_MEDIA")).isFalse();
        assertThat(may(player, "ENTER_OWN_STATS")).isFalse();
    }

    @Test
    void anOrganizerWhoDoesNotPlay_stillFindsTheGameAmongTheirOwn() {
        sayOut(owner);

        assertThat(listed(owner, MY_GAMES)).containsExactly(gameId);
        assertThat(feed(owner)).isEmpty();
    }

    @Test
    void aBlockDoesNotHideTheGame_fromSomebodyWhoHasAPlaceInIt() {
        Account stranger = account("out-stranger");
        sayOut(player);
        block(owner, player);
        block(owner, stranger);

        assertThat(listed(player, DISCOVER)).containsExactly(gameId);
        assertThat(listed(stranger, DISCOVER)).isEmpty();
    }

    @Test
    void inTheFeed_aBlockHidesTheGame_fromSomebodyWhoCannotCome() {
        Account friend = account("out-friend");
        gameId = startedGame(owner, "basketball", "format: FIVE_ON_FIVE", player, friend);
        followUser(player.tester(), friend.id());
        block(owner, player);
        assertThat(feed(player)).contains(gameId);

        sayOut(player);

        assertThat(feed(player)).doesNotContain(gameId);
    }

    private void sayOut(Account account) {
        rosters.sayOut(account.id(), Long.valueOf(gameId));
    }

    private static List<String> listed(Account reader, String filter) {
        return answer(reader, "games(input: { %s }, first: 10) { edges { node { id } } }".formatted(filter))
                .path("games.edges[*].node.id")
                .entityList(String.class)
                .get();
    }

    private static List<String> feed(Account reader) {
        return answer(reader, "followingActivityFeed(first: 10) { edges { node { id } } }")
                .path("followingActivityFeed.edges[*].node.id")
                .entityList(String.class)
                .get();
    }

    private List<Long> peopleInTheGame(Account reader) {
        return answer(reader, "game(id: %s) { sides { athletes { person { user { id } } } } }".formatted(gameId))
                .path("game.sides[*].athletes[*].person.user.id")
                .entityList(Long.class)
                .get();
    }

    private List<Long> followedPlayers(Account reader) {
        return answer(reader, "game(id: %s) { viewerFollowingUsers { nodes { id } } }".formatted(gameId))
                .path("game.viewerFollowingUsers.nodes[*].id")
                .entityList(Long.class)
                .get();
    }

    private Boolean may(Account account, String action) {
        return answer(account, "game(id: %s) { can(action: %s) }".formatted(gameId, action))
                .path("game.can")
                .entity(Boolean.class)
                .get();
    }

    private static GraphQlTester.Response answer(Account reader, String selection) {
        GraphQlTester.Response response =
                reader.tester().document("query { " + selection + " }").execute();
        response.errors().verify();
        return response;
    }
}
