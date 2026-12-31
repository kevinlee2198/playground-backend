package com.wilton.playground.league.shared.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.league.competition.domain.SeasonStatus;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.shared.domain.InvitationStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.jdbc.core.JdbcTemplate;

@Tag("conventions")
class NewestFirstIndexTest extends AbstractDataJpaTest {

    private static final int PAGE_SIZE = 20;
    private static final int CALLS_UNTIL_THE_PLAN_IS_SETTLED = 12;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private SeasonRepository seasons;

    @Autowired
    private InvitationRepository invitations;

    @BeforeEach
    void setUp() {
        jdbc.execute("SET LOCAL session_replication_role = replica");
    }

    @Test
    void theSeasonsOfALeague() {
        insertSeasons();

        assertReadsOnlyThePage(
                "season_league_newest_idx",
                () -> seasons.findByLeagueId(
                        1L, ScrollPosition.keyset(), Limit.of(PAGE_SIZE), GraphQLScrollUtil.NEWEST_FIRST));
    }

    @Test
    void theActiveSeasonsOfALeague() {
        insertSeasons();

        assertReadsOnlyThePage(
                "season_league_newest_idx",
                () -> seasons.findByLeagueIdAndStatus(
                        1L,
                        SeasonStatus.ACTIVE,
                        ScrollPosition.keyset(),
                        Limit.of(PAGE_SIZE),
                        GraphQLScrollUtil.NEWEST_FIRST));
    }

    @Test
    void theOpenInvitationsOfAPerson() {
        jdbc.execute("""
                INSERT INTO invitation (community_id, invitee_user_id, invited_by_id, status, sent_at)
                SELECT n, CASE WHEN n <= 1000 THEN 1 ELSE n END, 2, 'SENT', now() FROM generate_series(1, 20000) n""");
        jdbc.execute("ANALYZE invitation");

        assertReadsOnlyThePage(
                "invitation_open_invitee_newest_idx",
                () -> invitations.findByInviteeUserIdAndStatus(
                        1L,
                        InvitationStatus.SENT,
                        ScrollPosition.keyset(),
                        Limit.of(PAGE_SIZE),
                        GraphQLScrollUtil.NEWEST_FIRST));
    }

    private void insertSeasons() {
        jdbc.execute("""
                INSERT INTO season (league_id, name)
                SELECT CASE WHEN n <= 1000 THEN 1 ELSE n END, 'Season' FROM generate_series(1, 20000) n""");
        jdbc.execute("ANALYZE season");
    }

    private void assertReadsOnlyThePage(String index, Runnable list) {
        for (int call = 1; call < CALLS_UNTIL_THE_PLAN_IS_SETTLED; call++) {
            list.run();
        }
        long before = entriesReadFrom(index);

        list.run();

        assertThat(entriesReadFrom(index) - before)
                .as("entries that the list reads from %s for a page, and one more to see whether a page follows", index)
                .isEqualTo(PAGE_SIZE + 1);
    }

    private long entriesReadFrom(String index) {
        return jdbc.queryForObject("SELECT pg_stat_get_xact_tuples_returned(?::regclass)", Long.class, index);
    }
}
