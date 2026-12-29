package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.integration.StatementCounter.Statements;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class SideReadStatementsIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final int MANY_GAMES = 6;
    private static final int STATEMENTS_OF_A_SINGLES_PAGE = 16;
    private static final int STATEMENTS_OF_A_TEAM_PAGE = 16;
    private static final int STATEMENTS_OF_A_FEED_OF_ONE = 12;
    private static final int STATEMENTS_OF_A_LIVE_EVENT = 12;
    private static final String SIDES = """
            participants(first: 10) { edges { node {
              __typename id score { __typename }
              ... on TeamInstance {
                name roster { __typename ... on User { id displayName } } guests { id displayName }
              }
              ... on IndividualParticipant {
                participant { __typename ... on User { id displayName } ... on GuestParticipant { id displayName } }
              }
            } } }
            """;

    @Autowired
    private GameEventPublisher gameEventPublisher;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private Account owner;

    @BeforeEach
    void setUpOwner() {
        owner = account("side-reads-owner");
    }

    @Test
    void thePlayersOfASinglesGame_costTheSame_howeverManyGamesAreRead() {
        String gameId = null;
        for (int number = 0; number < MANY_GAMES; number++) {
            gameId = logTennisSingles(owner, me(), guest("Opponent"), true);
        }

        Statements page = pageOf(gameId);
        assertThat(page.count()).as("%s", page).isEqualTo(STATEMENTS_OF_A_SINGLES_PAGE);
        assertOneMoreReadForEachFurtherGame("TENNIS");
    }

    @Test
    void theTeamsOfAGame_costTheSame_howeverManyGamesAreRead() {
        String gameId = null;
        for (int number = 0; number < MANY_GAMES; number++) {
            gameId = logBasketball(
                    owner, named("Home", me(), guest("Teammate")), named("Away", guest("Opponent")), true);
        }

        Statements page = pageOf(gameId);
        assertThat(page.count()).as("%s", page).isEqualTo(STATEMENTS_OF_A_TEAM_PAGE);
        assertOneMoreReadForEachFurtherGame("BASKETBALL");
    }

    @Test
    void theFeed_costsTheSame_howeverManyPlayersAreOnTheGames() {
        Account follower = account("side-reads-follower");
        Account blocked = account("side-reads-blocked");
        followUser(follower.tester(), owner.id());
        block(follower, blocked);
        for (int number = 0; number < MANY_GAMES; number++) {
            loggedPublic(
                    owner,
                    BASKETBALL,
                    named("Home", me(), guest("Teammate")),
                    named("Away", player(blocked), guest("Opponent")));
        }

        Statements one = feedOf(follower, 1);
        assertThat(one.count()).as("%s", one).isEqualTo(STATEMENTS_OF_A_FEED_OF_ONE);
        Statements many = feedOf(follower, MANY_GAMES);
        assertThat(many.count() - one.count()).as("%s", many).isEqualTo(MANY_GAMES - 1);
    }

    @Test
    void aLiveEvent_costsTheSame() {
        String gameId =
                logBasketball(owner, named("Home", me(), guest("Teammate")), named("Away", guest("Opponent")), true);

        try (GameEventFeed feed = GameEventFeed.listening(
                authenticatedWsTester("side-reads-owner"),
                gameId,
                "... on GameChangedEvent { game { id canJoin: can(action: JOIN) %s } }".formatted(SIDES))) {
            Statements event = StatementCounter.statementsOnEveryThread(() -> {
                new TransactionTemplate(transactionManager)
                        .executeWithoutResult(_ -> gameEventPublisher.pushGameChanged(Long.valueOf(gameId)));
                assertThat(feed.next()).containsEntry("__typename", GameEventFeed.GAME_CHANGED);
            });

            assertThat(event.count()).as("%s", event).isEqualTo(STATEMENTS_OF_A_LIVE_EVENT);
        }
    }

    private Statements feedOf(Account viewer, int games) {
        return StatementCounter.preparedStatements(() -> viewer.tester()
                .document("""
                        query {
                          followingActivityFeed(first: %d) { edges { node {
                            id viewerFollowingUsers { nodes { id } } %s
                          } } }
                        }
                        """.formatted(games, SIDES))
                .execute()
                .path("followingActivityFeed.edges[*].node.participants.edges[*].node.id")
                .entityList(String.class)
                .hasSize(2 * games));
    }

    private void assertOneMoreReadForEachFurtherGame(String sport) {
        Statements many = listOf(sport, MANY_GAMES);
        assertThat(many.count() - listOf(sport, 1).count()).as("%s", many).isEqualTo(MANY_GAMES - 1);
    }

    private Statements listOf(String sport, int games) {
        return StatementCounter.preparedStatements(() -> owner.tester()
                .document("""
                        query {
                          games(input: { organizedByMe: true, sportType: %s }, first: %d) { edges { node { %s } } }
                        }
                        """.formatted(sport, games, SIDES))
                .execute()
                .path("games.edges[*].node.participants.edges[*].node.id")
                .entityList(String.class)
                .hasSize(2 * games));
    }

    private Statements pageOf(String gameId) {
        return StatementCounter.preparedStatements(() -> owner.tester()
                .document("query { game(id: %s) { id canJoin: can(action: JOIN) %s } }".formatted(gameId, SIDES))
                .execute()
                .path("game.participants.edges[*].node.id")
                .entityList(String.class)
                .hasSize(2));
    }
}
