package com.wilton.playground.statistic.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.statistic.domain.StatField;
import com.wilton.playground.statistic.domain.StatFieldKind;
import com.wilton.playground.statistic.domain.StatRule;
import com.wilton.playground.statistic.domain.StatSheet;
import com.wilton.playground.statistic.domain.baseball.BaseballBattingStats;
import com.wilton.playground.statistic.domain.baseball.BaseballFieldingStats;
import com.wilton.playground.statistic.domain.baseball.BaseballPitchingStats;
import com.wilton.playground.statistic.domain.basketball.BasketballStats;
import com.wilton.playground.statistic.domain.football.FootballDefensiveStats;
import com.wilton.playground.statistic.domain.football.FootballOffensiveStats;
import com.wilton.playground.statistic.domain.football.FootballSpecialTeamsStats;
import com.wilton.playground.statistic.domain.pickleball.PickleballStats;
import com.wilton.playground.statistic.domain.tennis.TennisStats;
import com.wilton.playground.statistic.domain.volleyball.VolleyballStats;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.sql.Statement;
import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;

@Tag("conventions")
class StatsCheckConstraintsTest extends AbstractDataJpaTest {

    private static final Pattern CHECK_CONSTRAINT = Pattern.compile("check constraint \"(\\w+)\"");

    @Autowired
    private JdbcTemplate jdbc;

    private Long gameId;

    private record StatsTable(String name, StatSheet<?> sheet) {

        String ranges() {
            return name + "_ranges";
        }

        String rules() {
            return name + "_rules";
        }

        @Override
        public String toString() {
            return name;
        }
    }

    static Stream<StatsTable> statsTables() {
        return Stream.of(
                new StatsTable("basketball_stats", BasketballStats.SHEET),
                new StatsTable("pickleball_stats", PickleballStats.SHEET),
                new StatsTable("tennis_stats", TennisStats.SHEET),
                new StatsTable("volleyball_stats", VolleyballStats.SHEET),
                new StatsTable("football_offensive_stats", FootballOffensiveStats.SHEET),
                new StatsTable("football_defensive_stats", FootballDefensiveStats.SHEET),
                new StatsTable("football_special_teams_stats", FootballSpecialTeamsStats.SHEET),
                new StatsTable("baseball_batting_stats", BaseballBattingStats.SHEET),
                new StatsTable("baseball_pitching_stats", BaseballPitchingStats.SHEET),
                new StatsTable("baseball_fielding_stats", BaseballFieldingStats.SHEET));
    }

    static Stream<StatsTable> statsTablesWithRules() {
        return statsTables().filter(table -> !table.sheet().rules().isEmpty());
    }

    @BeforeEach
    void setUpGameAndPlayer() {
        jdbc.update("insert into playground_user (id, keycloak_sub, username, first_name, last_name, locale)"
                + " values (1, 'check-sub', 'check-user', 'First', 'Last', 'en')");
        gameId = jdbc.queryForObject(
                "insert into game (sport_type, game_status, start_date, time_zone)"
                        + " values ('BASKETBALL', 'SCHEDULED', now(), 'UTC') returning id",
                Long.class);
    }

    @ParameterizedTest
    @MethodSource("statsTables")
    void everyColumn_holdsWhatItsKindAccepts_andNothingElse(StatsTable table) {
        for (StatField<?> field : table.sheet().fields()) {
            if (field.kind() == StatFieldKind.FLAG) {
                continue;
            }
            int storedPerUnit = field.kind() == StatFieldKind.INNINGS ? 3 : 1;
            int min = field.kind().min() * storedPerUnit;
            int max = field.kind().max() * storedPerUnit;

            assertThat(refusing(table, value(field.name(), min)))
                    .as(field.name())
                    .isEmpty();
            assertThat(refusing(table, value(field.name(), max)))
                    .as(field.name())
                    .isEmpty();
            assertThat(refusing(table, value(field.name(), min - 1)))
                    .as(field.name())
                    .contains(table.ranges());
            assertThat(refusing(table, value(field.name(), max + 1)))
                    .as(field.name())
                    .contains(table.ranges());
        }
    }

    @ParameterizedTest
    @MethodSource("statsTablesWithRules")
    void everyRule_holdsInTheTable(StatsTable table) {
        for (StatRule rule : table.sheet().rules()) {
            switch (rule) {
                case StatRule.NotMore notMore -> assertNotMore(table, notMore);
                case StatRule.AtMostOne atMostOne -> assertAtMostOne(table, atMostOne);
            }
        }
    }

    @Test
    void theCatalogue_holdsExactlyTheRangesAndRulesOfTheSheets() {
        Map<String, Set<Set<String>>> expected = new TreeMap<>();
        statsTables().forEach(table -> {
            expected.put(
                    table.ranges(),
                    table.sheet().fields().stream()
                            .filter(field -> field.kind() != StatFieldKind.FLAG)
                            .map(field -> Set.of(column(field.name())))
                            .collect(Collectors.toSet()));
            if (!table.sheet().rules().isEmpty()) {
                expected.put(
                        table.rules(),
                        table.sheet().rules().stream()
                                .map(StatsCheckConstraintsTest::columnsOf)
                                .collect(Collectors.toSet()));
            }
        });

        Map<String, Set<Set<String>>> inTheCatalogue = new TreeMap<>();
        jdbc.query(
                """
                select c.conname, pg_get_constraintdef(c.oid) as definition,
                       array(select attname::text from pg_attribute where attrelid = t.oid and attnum > 0) as columns
                from pg_class t
                join pg_constraint c on c.conrelid = t.oid and c.contype = 'c'
                where t.relkind = 'r' and t.relname like '%\\_stats'
                """,
                row -> {
                    Set<String> columns =
                            Set.of((String[]) row.getArray("columns").getArray());
                    inTheCatalogue.put(
                            row.getString("conname"),
                            Arrays.stream(row.getString("definition").split(" AND "))
                                    .map(condition -> Arrays.stream(condition.split("\\W+"))
                                            .filter(columns::contains)
                                            .collect(Collectors.toSet()))
                                    .collect(Collectors.toSet()));
                });
        assertThat(inTheCatalogue).isEqualTo(expected);
    }

    @Test
    void everyStatsTable_isCheckedHere() {
        assertThat(jdbc.queryForList(
                        "select relname::text from pg_class where relkind = 'r' and relname like '%\\_stats'",
                        String.class))
                .containsExactlyInAnyOrderElementsOf(
                        statsTables().map(StatsTable::name).toList());
    }

    private static Set<String> columnsOf(StatRule rule) {
        Stream<String> limit =
                switch (rule) {
                    case StatRule.NotMore notMore -> Stream.of(notMore.limit());
                    case StatRule.AtMostOne _ -> Stream.empty();
                };
        return Stream.concat(rule.parts().stream(), limit)
                .map(StatsCheckConstraintsTest::column)
                .collect(Collectors.toSet());
    }

    private void assertNotMore(StatsTable table, StatRule.NotMore rule) {
        String limit = value(rule.limit(), 2);
        for (String part : rule.parts()) {
            assertThat(refusing(table, value(part, 3))).as(part).isEmpty();
            assertThat(refusing(table, limit, value(part, 2))).as(part).isEmpty();
            assertThat(refusing(table, limit, value(part, 3))).as(part).contains(table.rules());
        }
        String[] oneEach = Stream.concat(
                        Stream.of(value(rule.limit(), rule.parts().size() - 1)),
                        rule.parts().stream().map(part -> value(part, 1)))
                .toArray(String[]::new);
        assertThat(refusing(table, oneEach)).as("all parts together").contains(table.rules());
    }

    private void assertAtMostOne(StatsTable table, StatRule.AtMostOne rule) {
        for (String flag : rule.parts()) {
            assertThat(refusing(table, column(flag) + " = true")).as(flag).isEmpty();
            for (String other : rule.parts()) {
                if (!other.equals(flag)) {
                    assertThat(refusing(table, column(flag) + " = true", column(other) + " = true"))
                            .as(flag + " and " + other)
                            .contains(table.rules());
                }
            }
        }
    }

    private Optional<String> refusing(StatsTable table, String... values) {
        return jdbc.execute((ConnectionCallback<Optional<String>>) connection -> {
            Savepoint before = connection.setSavepoint();
            try (Statement statement = connection.createStatement()) {
                statement.executeUpdate(
                        "insert into %s (game_id, user_id) values (%d, 1)".formatted(table.name(), gameId));
                statement.executeUpdate("update %s set %s".formatted(table.name(), String.join(", ", values)));
                return Optional.empty();
            } catch (SQLException e) {
                return Optional.of(constraintOf(e));
            } finally {
                connection.rollback(before);
            }
        });
    }

    private static String constraintOf(SQLException e) throws SQLException {
        Matcher constraint = CHECK_CONSTRAINT.matcher(e.getMessage());
        if (constraint.find()) {
            return constraint.group(1);
        }
        throw e;
    }

    private static String value(String field, int stored) {
        return column(field) + " = " + stored;
    }

    private static String column(String field) {
        return field.equals("inningsPitched")
                ? "innings_pitched_thirds"
                : field.replaceAll("([A-Z])", "_$1").toLowerCase();
    }
}
