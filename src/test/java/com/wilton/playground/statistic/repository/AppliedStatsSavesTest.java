package com.wilton.playground.statistic.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.statistic.repository.AppliedStatsSaves.AppliedStatsSave;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@Import(AppliedStatsSaves.class)
class AppliedStatsSavesTest extends AbstractDataJpaTest {

    @Autowired
    private AppliedStatsSaves appliedStatsSaves;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void aSaveIsFoundAgainAsItWasRecorded() {
        insertSaver();
        Long gameId = jdbc.queryForObject(
                "insert into game (sport_type, game_status, start_date, time_zone)"
                        + " values ('BASKETBALL', 'SCHEDULED', now(), 'UTC') returning id",
                Long.class);
        UUID requestId = UUID.randomUUID();
        AppliedStatsSave save = new AppliedStatsSave(gameId, 1L, StatCategory.BASKETBALL);

        assertThat(appliedStatsSaves.flushAndWaitToAdd(requestId, save)).isTrue();

        assertThat(appliedStatsSaves.find(requestId)).contains(save);
    }

    @Test
    void forgetOldest_deletesAHundredRequests_alsoWhenThePlannerPicksANestedLoop() {
        insertSaver();
        jdbc.update("""
                with played as (
                    insert into game (sport_type, game_status, start_date, time_zone)
                    values ('BASKETBALL', 'SCHEDULED', now(), 'UTC')
                    returning id
                )
                insert into stats_save_request (id, game_id, saver_id, category, created_at)
                select gen_random_uuid(), played.id, 1, 'BASKETBALL', now() - interval '8 days'
                from played, generate_series(1, 1000)
                """);
        for (String otherPlan : List.of("hashjoin", "mergejoin", "hashagg", "sort", "material", "memoize")) {
            jdbc.execute("set local enable_" + otherPlan + " = off");
        }

        appliedStatsSaves.forgetOldest();

        assertThat(jdbc.queryForObject("select count(*) from stats_save_request", Long.class))
                .isEqualTo(900);
    }

    private void insertSaver() {
        jdbc.update("insert into playground_user (id, keycloak_sub, username, first_name, last_name, locale)"
                + " values (1, 'saver-sub', 'saver', 'First', 'Last', 'en')");
    }
}
