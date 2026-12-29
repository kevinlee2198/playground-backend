package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.integration.StatementCounter.Statements;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SideReadStatementsIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final int MANY_GAMES = 6;
    private static final int STATEMENTS_OF_A_SINGLES_PAGE = 21;
    private static final int STATEMENTS_OF_A_TEAM_PAGE = 20;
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
