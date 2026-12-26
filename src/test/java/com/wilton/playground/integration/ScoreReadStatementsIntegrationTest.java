package com.wilton.playground.integration;

import static com.wilton.playground.integration.RequestThreadResumption.completingFirst;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.integration.StatementCounter.Statement;
import com.wilton.playground.integration.StatementCounter.Statements;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ScoreReadStatementsIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final int MANY_GAMES = 6;

    private Account owner;

    @BeforeEach
    void provisionTheOwner() {
        owner = account("score-reads-owner");
    }

    @Test
    void theScoresOfManyVolleyballGames_areOneRead() {
        for (int number = 0; number < MANY_GAMES; number++) {
            String gameId = loggedGameId(logGameRaw(
                    owner,
                    input(
                            "{ volleyball: { format: INDOOR } }",
                            yesterdayInChicago(),
                            side(owner, named("Home"), null),
                            side(owner, named("Away"), null),
                            "")));
            save(gameId, "team_instance", "{ sets: [{ points: 25 }, { points: 25 }] }");
        }

        assertOneReadOf("sets_score", "VOLLEYBALL");
    }

    @Test
    void theScoresOfManySinglesTennisGames_areOneRead() {
        for (int number = 0; number < MANY_GAMES; number++) {
            String gameId = logTennisSingles(owner, me(), guest("Dave"), false);
            save(gameId, "individual_participant", "{ tennisSets: [{ games: 6 }, { games: 7 }] }");
        }

        assertOneReadOf("tennis_score", "TENNIS");
    }

    private void assertOneReadOf(String table, String sport) {
        assertThat(readsOf(table, sport, 1)).hasSize(1);
        assertThat(readsOf(table, sport, MANY_GAMES)).hasSize(1);
        completingFirst(
                path -> path.toString().equals("/games/edges[0]/node/participants"),
                () -> assertThat(readsOf(table, sport, MANY_GAMES))
                        .as("when the sides of one game are there before those of the others")
                        .hasSize(1));
    }

    private List<Statement> readsOf(String table, String sport, int games) {
        Statements statements = StatementCounter.preparedStatements(() -> {
            List<Object> scores = owner.tester()
                    .document("""
                            query {
                              games(input: { organizedByMe: true, sportType: %s }, first: %d) { edges { node {
                                participants(first: 10) { edges { node {
                                  score { ...Totals }
                                  again: score { ...Totals }
                                } } }
                              } } }
                            }
                            fragment Totals on SideScore {
                              ... on SetsScore { setsWon sets { points } }
                              ... on TennisScore { setsWon sets { games } }
                            }
                            """.formatted(sport, games))
                    .execute()
                    .path("games.edges[*].node.participants.edges[*].node.score.setsWon")
                    .entityList(Object.class)
                    .get();
            assertThat(scores).hasSize(2 * games);
        });
        return statements.statements().stream()
                .filter(statement -> statement.sql().contains(table))
                .toList();
    }

    private void save(String gameId, String sideTable, String score) {
        assertThat(mutationTypename(owner, saveGameScore(sidesOf(gameId, sideTable), score, score)))
                .isEqualTo("SaveGameScoreResponse");
    }
}
