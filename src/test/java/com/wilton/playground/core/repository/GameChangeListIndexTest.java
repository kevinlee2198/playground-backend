package com.wilton.playground.core.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

@Tag("conventions")
class GameChangeListIndexTest extends AbstractDataJpaTest {

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void preferIndexes() {
        jdbc.execute("SET LOCAL enable_seqscan = off");
        jdbc.execute("SET LOCAL enable_bitmapscan = off");
    }

    @Test
    void theHistoryOfAGame_isReadInOrderFromTheIndex_onItsFirstAndOnALaterPage() {
        for (String after : List.of("", "AND (changed_at < now() OR changed_at = now() AND id < 5)")) {
            List<String> plan = jdbc.queryForList(
                    "EXPLAIN (COSTS OFF) SELECT * FROM game_change WHERE game_id = 1 " + after
                            + " ORDER BY changed_at DESC, id DESC LIMIT 21",
                    String.class);

            assertThat(plan)
                    .as(String.join("\n", plan))
                    .anyMatch(line -> line.contains("Index Scan using game_change_game_idx"))
                    .noneMatch(line -> line.contains("Sort"));
        }
    }
}
