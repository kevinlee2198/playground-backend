package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.integration.StatementCounter.Statements;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class GameSidesStatementsIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final int MANY_GAMES = 6;
    private static final int STATEMENTS_OF_A_PAGE = 18;
    private static final int STATEMENTS_OF_A_FEED = 12;
    private static final int STATEMENTS_OF_A_LIVE_EVENT = 14;
    private static final String SIDES = """
            participationType
            sides {
              id name score { __typename }
              athletes { id person { name user { id displayName } } }
            }
            """;

    @Autowired
    private GameEventPublisher gameEventPublisher;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private Account owner;
    private Account other;

    @BeforeEach
    void setUpAccounts() {
        owner = account("sides-count-owner");
        other = account("sides-count-other");
    }

    @Test
    void aListOfTeamGames_costsTheSame_howeverManyGamesSidesAndAthletesItHas() {
        String gameId = teamGame();
        Statements one = listOf("BASKETBALL", 1);
        for (int number = 1; number < MANY_GAMES; number++) {
            teamGame();
        }
        for (int number = 0; number < MANY_GAMES; number++) {
            Account another = account("sides-count-another-" + number);
            rosters.putOnTeam(another.id(), sidesOf(gameId).first());
            rosters.putGuestOnTeam(
                    "Guest " + number, owner.id(), sidesOf(gameId).second());
            rosters.addSide(Long.valueOf(gameId), 3 + number, "Side " + number);
        }

        Statements many = listOf("BASKETBALL", MANY_GAMES);

        assertThat(many.count()).as("%s\n%s", one, many).isEqualTo(one.count());
        assertPageCosts(gameId);
    }

    @Test
    void aListOfSinglesGames_costsTheSame_howeverManyGamesItHas() {
        String gameId = logTennisSingles(owner, me(), player(other), true);
        Statements one = listOf("TENNIS", 1);
        for (int number = 1; number < MANY_GAMES; number++) {
            logTennisSingles(owner, me(), guest("Opponent"), true);
        }

        Statements many = listOf("TENNIS", MANY_GAMES);

        assertThat(many.count()).as("%s\n%s", one, many).isEqualTo(one.count());
        assertPageCosts(gameId);
    }

    @Test
    void theFeed_costsTheSame_howeverManyGamesItShows() {
        Account follower = account("sides-count-follower");
        followUser(follower.tester(), owner.id());
        block(follower, other);
        for (int number = 0; number < MANY_GAMES; number++) {
            loggedForTheLink(
                    owner,
                    BASKETBALL,
                    named("Home", me(), guest("Teammate")),
                    named("Away", player(other), guest("Opponent")));
        }

        for (int games : new int[] {1, MANY_GAMES}) {
            Statements feed = feedOf(follower, games);
            assertThat(feed.count()).as("%s", feed).isEqualTo(STATEMENTS_OF_A_FEED);
        }
    }

    @Test
    void aLiveEvent_costsTheSame() {
        String gameId = teamGame();
        Object sides =
                field(body(owner, RosterQueries.ofGame(gameId, SIDES)), "game").get("sides");

        try (GameEventFeed feed = GameEventFeed.listening(
                authenticatedWsTester("sides-count-owner"),
                gameId,
                "... on GameChangedEvent { game { id canJoin: can(action: JOIN) %s } }".formatted(SIDES))) {
            Statements event = StatementCounter.statementsOnEveryThread(() -> {
                new TransactionTemplate(transactionManager)
                        .executeWithoutResult(_ -> gameEventPublisher.pushGameChanged(Long.valueOf(gameId)));
                assertThat(map(feed.next().get("game"))).containsEntry("sides", sides);
            });

            assertThat(event.count()).as("%s", event).isEqualTo(STATEMENTS_OF_A_LIVE_EVENT);
        }
    }

    private String teamGame() {
        return logBasketball(
                owner, named("Home", me(), guest("Teammate")), named("Away", player(other), guest("Opponent")), true);
    }

    private void assertPageCosts(String gameId) {
        Statements page = StatementCounter.preparedStatements(() -> owner.tester()
                .document(RosterQueries.ofGame(gameId, "canJoin: can(action: JOIN) " + SIDES))
                .execute()
                .path("game.sides[1].id")
                .hasValue());
        assertThat(page.count()).as("%s", page).isEqualTo(STATEMENTS_OF_A_PAGE);
    }

    private Statements listOf(String sport, int games) {
        return StatementCounter.preparedStatements(() -> owner.tester()
                .document("""
                        query {
                          games(input: { organizedByMe: true, sportType: %s }, first: %d) { edges { node { %s } } }
                        }
                        """.formatted(sport, games, SIDES))
                .execute()
                .path("games.edges[*].node.participationType")
                .entityList(String.class)
                .hasSize(games));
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
                .path("followingActivityFeed.edges[*].node.sides[*].id")
                .entityList(String.class)
                .hasSize(2 * games));
    }
}
