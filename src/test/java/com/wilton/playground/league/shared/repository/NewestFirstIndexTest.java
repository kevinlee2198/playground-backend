package com.wilton.playground.league.shared.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

@Tag("conventions")
class NewestFirstIndexTest extends AbstractDataJpaTest {

    @Autowired
    private JdbcTemplate jdbc;

    @ParameterizedTest
    @CsvSource(
            quoteCharacter = '"',
            value = {
                "season_league_newest_idx, season WHERE league_id = 1",
                "season_league_newest_idx, season WHERE league_id = 1 AND status = 'ACTIVE'",
                "invitation_open_community_newest_idx, invitation WHERE community_id = 1 AND status = 'SENT'",
                "invitation_open_invitee_newest_idx, invitation WHERE invitee_user_id = 1 AND status = 'SENT'"
            })
    void aListIsReadInOrderFromItsIndex(String index, String rows) {
        jdbc.execute("SET LOCAL enable_seqscan = off");
        jdbc.execute("SET LOCAL enable_bitmapscan = off");
        jdbc.execute("SET LOCAL enable_sort = off");

        List<String> plan = jdbc.queryForList(
                "EXPLAIN (COSTS OFF) SELECT * FROM " + rows + " ORDER BY created_date DESC, id DESC LIMIT 21",
                String.class);

        assertThat(plan)
                .anyMatch(line -> line.contains("Index Scan using " + index))
                .noneMatch(line -> line.contains("Sort"));
    }
}
