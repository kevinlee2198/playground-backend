package com.wilton.playground.core.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.common.repository.CommunityRows;
import com.wilton.playground.core.domain.GameKind;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.SimpleJdbcInsert;

@Tag("conventions")
class GameParentSchemaTest extends AbstractDataJpaTest {

    @Autowired
    private JdbcTemplate jdbc;

    private Map<String, Object> inTheSeason;
    private Map<String, Object> inTheGroup;
    private Map<String, Object> inAnotherGroup;
    private Map<String, Object> ofTheGroupsSeries;

    @BeforeEach
    void aSeasonAndTwoGroups() {
        Long creatorId = jdbc.queryForObject("""
                        insert into playground_user (keycloak_sub, username, locale)
                        values ('parents-founder', 'parents-founder', 'en') returning id
                        """, Long.class);
        CommunityRows communities = new CommunityRows(jdbc);
        Long groupId = communities.group(creatorId, "Tuesday");
        Long seriesId = communities.gameSeries(groupId, "BASKETBALL");
        inTheSeason = Map.of(
                "season_id",
                communities.season(communities.league(null, creatorId, "Hoops"), "Spring"),
                "kind",
                "REGULAR");
        inTheGroup = Map.of("group_id", groupId);
        inAnotherGroup = Map.of("group_id", communities.group(creatorId, "Friday"));
        ofTheGroupsSeries =
                Map.of("source_series_id", seriesId, "source_occurrence_date", LocalDate.parse("2026-04-20"));
    }

    @Test
    void aGame_namesItsLeagueOnlyThroughTheSeason() {
        assertThat(jdbc.queryForList(
                        "select column_name from information_schema.columns"
                                + " where table_name = 'game' and column_name in ('league_id', 'season_id')",
                        String.class))
                .containsExactly("season_id");
    }

    @Test
    void aGameInASeasonAndAGroup_isRefused() {
        assertRefused("game_season_or_group", () -> insert("PUBLIC", inTheSeason, inTheGroup));
    }

    @Test
    void aGameOfASeriesWithoutItsGroup_isRefused() {
        assertRefused("game_series_in_group", () -> insert("PRIVATE", ofTheGroupsSeries));
    }

    @Test
    void aGameOfASeries_inTheGroupOfTheSeries_isAccepted() {
        insert("PRIVATE", ofTheGroupsSeries, inTheGroup);
    }

    @Test
    void aGameOfASeries_inAnotherGroup_isRefused() {
        assertRefused("game_series_of_group", () -> insert("PRIVATE", ofTheGroupsSeries, inAnotherGroup));
    }

    @ParameterizedTest
    @ValueSource(strings = {"PUBLIC", "PRIVATE"})
    void aGameInASeasonOrAGroup_isForEverybodyOrForItsPeople(String visibility) {
        insert(visibility, inTheSeason);
        insert(visibility, inTheGroup);
    }

    @Test
    void joiningByInvitation_inASeason_isRefused() {
        assertRefused("game_season_visibility", () -> insert("PROTECTED", inTheSeason));
    }

    @Test
    void joiningByInvitation_inAGroup_isRefused_andStaysForAGameThatBelongsToNothing() {
        insert("PROTECTED");

        assertRefused("game_group_visibility", () -> insert("PROTECTED", inTheGroup));
    }

    @ParameterizedTest
    @EnumSource(GameKind.class)
    void aGameInASeason_isOfAnyKind(GameKind kind) {
        insert("PUBLIC", inTheSeason, Map.of("kind", kind.name()));
    }

    @Test
    void aGameInASeason_ofAnUnknownKind_isRefused() {
        assertRefused("game_kind_check", () -> insert("PUBLIC", inTheSeason, Map.of("kind", "PRACTICE")));
    }

    @Test
    void aGameInASeasonWithoutAKind_isRefused() {
        Map<String, Object> onlyTheSeason = Map.of("season_id", inTheSeason.get("season_id"));

        assertRefused("game_kind_in_season", () -> insert("PUBLIC", onlyTheSeason));
    }

    @Test
    void aGameInNoSeasonWithAKind_isRefused() {
        assertRefused("game_kind_in_season", () -> insert("PUBLIC", inTheGroup, Map.of("kind", "FRIENDLY")));
    }

    @Test
    void whoEntersNumbers_isKeptOnAGame_onlyOutsideASeason() {
        Map<String, Object> aChoice = Map.of("stat_entry_mode", "MANAGER_ONLY");

        insert("PUBLIC", aChoice);
        insert("PUBLIC", inTheGroup, aChoice);

        assertRefused("game_stat_entry_mode_outside_seasons", () -> insert("PUBLIC", inTheSeason, aChoice));
    }

    @Test
    void aGameInNoSeason_withoutAChoiceOfWhoEntersNumbers_isRefused() {
        Map<String, Object> noChoice = new HashMap<>();
        noChoice.put("stat_entry_mode", null);

        assertRefused("game_stat_entry_mode_outside_seasons", () -> insert("PUBLIC", noChoice));
    }

    @Test
    void aGroupWithAGame_isNotDeleted() {
        insert("PRIVATE", inTheGroup);
        delete(inAnotherGroup);

        assertRefused("game_group_id_fkey", () -> delete(inTheGroup));
    }

    private void delete(Map<String, Object> group) {
        jdbc.update("delete from casual_group where id = ?", group.get("group_id"));
    }

    @SafeVarargs
    private void insert(String visibility, Map<String, Object>... belongsTo) {
        Map<String, Object> row = new HashMap<>(Map.of(
                "sport_type",
                "BASKETBALL",
                "game_status",
                "SCHEDULED",
                "start_date",
                LocalDate.parse("2026-04-20").atStartOfDay(),
                "time_zone",
                "UTC",
                "visibility",
                visibility));
        List.of(belongsTo).forEach(row::putAll);
        if (row.containsKey("season_id")) {
            row.putIfAbsent("stat_entry_mode", null);
        }
        new SimpleJdbcInsert(jdbc)
                .withTableName("game")
                .usingColumns(row.keySet().toArray(String[]::new))
                .execute(row);
    }

    private static void assertRefused(String constraint, ThrowingCallable change) {
        assertThatThrownBy(change)
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasStackTraceContaining(constraint);
    }
}
