package com.wilton.playground.integration;

import static com.wilton.playground.integration.StatsTestClient.row;
import static com.wilton.playground.integration.StatsTestClient.save;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.integration.StatementCounter.Statements;
import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class StatsSaveStatementsIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final int WHOLE_TEAM = 30;

    @Test
    void savingAWholeTeam_readsAsOftenAsSavingTwoRows() {
        Account owner = account("sss-owner");
        List<Account> players = Stream.concat(
                        Stream.of(owner),
                        IntStream.range(1, WHOLE_TEAM).mapToObj(number -> account("sss-player-" + number)))
                .toList();
        String gameId = startedGameOf(owner, players);
        statementsOfSaving(owner, gameId, players);

        Statements twoRows = statementsOfSaving(owner, gameId, players.subList(0, 2));
        Statements wholeTeam = statementsOfSaving(owner, gameId, players);

        assertThat(roleLookups(twoRows)).as("saving two rows: %s", twoRows).isPositive();
        assertThat(roleLookups(wholeTeam))
                .as("saving %d rows: %s", WHOLE_TEAM, wholeTeam)
                .isEqualTo(roleLookups(twoRows));
        assertThat(reads(wholeTeam))
                .as("saving %d rows: %s", WHOLE_TEAM, wholeTeam)
                .isEqualTo(reads(twoRows));
    }

    private static Statements statementsOfSaving(Account owner, String gameId, List<Account> players) {
        String[] rows =
                players.stream().map(player -> row(player.id(), "assists: 2")).toArray(String[]::new);
        return StatementCounter.preparedStatements(
                () -> save(owner.tester(), StatsMutation.BASKETBALL, gameId, "id", rows)
                        .path("saveBasketballStats.stats")
                        .entityList(Object.class)
                        .hasSize(players.size()));
    }

    private static long reads(Statements statements) {
        return statements.statements().stream()
                .filter(statement -> statement.sql().startsWith("select"))
                .count();
    }

    private static long roleLookups(Statements statements) {
        return statements.statements().stream()
                .map(StatementCounter.Statement::sql)
                .filter(sql -> sql.contains("group_membership")
                        || sql.contains("league_membership")
                        || sql.contains("organization_admin")
                        || sql.contains("from game_member"))
                .count();
    }

    private String startedGameOf(Account owner, List<Account> players) {
        String gameId = createPublicBasketballGameAndGetId(owner.tester());
        Object[] userIds = players.stream().map(Account::id).toArray();
        assertThat(mutationTypename(owner, RosterMutations.addSide(gameId, "Home", userIds)))
                .isEqualTo(RosterMutations.SIDE_ADDED);
        assertThat(mutationTypename(owner, "startGame(input: { id: %s })".formatted(gameId)))
                .isEqualTo("StartGameResponse");
        return gameId;
    }
}
