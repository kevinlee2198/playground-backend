package com.wilton.playground.league.competition.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

@Tag("conventions")
class LeagueGameIndexCoverageTest extends AbstractDataJpaTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void everyForeignKeyColumn_isLeadingColumnOfAnIndex() {
        List<String> unindexed = jdbc.queryForList("""
                select c.conrelid::regclass || '.' || a.attname
                from pg_constraint c
                join pg_attribute a on a.attrelid = c.conrelid and a.attnum = c.conkey[1]
                where c.contype = 'f'
                  and array_length(c.conkey, 1) = 1
                  and c.conrelid in ('game'::regclass, 'game_result'::regclass, 'game_result_audit'::regclass,
                                     'resource_metadata'::regclass, 'game_media'::regclass,
                                     'stats_save_request'::regclass, 'game_side'::regclass,
                                     'game_athlete'::regclass)
                  and not exists (
                    select 1 from pg_index i
                    where i.indrelid = c.conrelid
                      and i.indkey[0] = c.conkey[1]
                      and (i.indpred is null
                           or pg_get_expr(i.indpred, i.indrelid) in (
                               '(' || a.attname || ' IS NOT NULL)', a.attname || ' IS NOT NULL')))
                order by 1
                """, String.class);

        assertThat(unindexed).as("foreign key columns without a leading index").isEmpty();
    }
}
