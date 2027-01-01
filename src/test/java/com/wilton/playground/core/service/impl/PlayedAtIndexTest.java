package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.common.security.queryplan.SqlQueryPlanResult;
import com.wilton.playground.core.service.dto.QueryGameRequest;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

@Tag("conventions")
class PlayedAtIndexTest extends AbstractDataJpaTest {

    @Autowired
    private JdbcTemplate jdbc;

    @ParameterizedTest
    @CsvSource({
        "game_status, IN_PROGRESS, game_status_played_at_idx",
        "sport_type, TENNIS, game_sport_played_at_idx",
        "venue_id, 1, game_venue_played_at_idx",
    })
    void gamesByWhenTheyWerePlayed_areReadInOrderFromTheIndex(String column, String value, String index) {
        jdbc.execute("SET LOCAL enable_seqscan = off");
        jdbc.execute("SET LOCAL enable_bitmapscan = off");

        List<String> plan = jdbc.queryForList(
                "EXPLAIN (COSTS OFF) SELECT g.id FROM game g WHERE g.%s = '%s' ORDER BY %s DESC LIMIT 20"
                        .formatted(column, value, GameQueryBuilder.PLAYED_AT),
                String.class);

        assertThat(plan)
                .as(String.join("\n", plan))
                .anyMatch(line -> line.contains("Index Scan Backward using " + index))
                .noneMatch(line -> line.contains("Sort"));
    }

    @Test
    void currentAndRecentGames_areFoundThroughTheIndexes() {
        jdbc.execute("SET LOCAL enable_seqscan = off");
        QueryGameRequest request = new QueryGameRequest();
        request.setActiveAfter(Instant.EPOCH);
        GameQueryBuilder.Result query = GameQueryBuilder.build(
                        request, new SqlQueryPlanResult.AlwaysAllowed(), null, null, Set.of())
                .orElseThrow();

        List<String> plan = new NamedParameterJdbcTemplate(jdbc)
                .queryForList(
                        "EXPLAIN (COSTS OFF) " + query.sql(),
                        Map.of("activeAfter", Timestamp.from(request.getActiveAfter())),
                        String.class);

        assertThat(plan)
                .as(String.join("\n", plan))
                .anyMatch(line -> line.contains("Bitmap Index Scan on game_last_played_at_idx"))
                .noneMatch(line -> line.contains("Seq Scan"));
    }
}
