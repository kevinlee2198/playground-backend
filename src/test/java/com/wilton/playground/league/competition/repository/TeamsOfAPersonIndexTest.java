package com.wilton.playground.league.competition.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.league.shared.domain.MembershipEndReason;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

@Tag("conventions")
class TeamsOfAPersonIndexTest extends AbstractDataJpaTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private LeagueTeamPlayerRepository players;

    @BeforeEach
    void manyTeamPlayers() {
        jdbc.execute("SET LOCAL session_replication_role = replica");
        jdbc.execute(
                "INSERT INTO league_team (id, season_id, name) SELECT -n, -1, 'Team' FROM generate_series(1, 2000) n");
        jdbc.execute("""
                INSERT INTO league_team_player (team_id, person_id, joined_at, ended_at, end_reason)
                SELECT -(n % 2000) - 1, -(n / 2) - 1, now(),
                  CASE WHEN n % 2 = 1 THEN now() END, CASE WHEN n % 2 = 1 THEN 'CLAIMED' END
                FROM generate_series(0, 19999) n""");
        jdbc.execute("ANALYZE league_team");
        jdbc.execute("ANALYZE league_team_player");
    }

    @Test
    void theTeamsOfAName_areFoundWithoutReadingEveryTeamPlayer() {
        assertThat(players.findTeamIdsByPersonId(-1L)).hasSize(2);

        assertThat(teamPlayersReadOneByOne()).isZero();
    }

    @Test
    void thePlacesThatEndedWhenANameWasTaken_areFoundWithoutReadingEveryTeamPlayer() {
        assertThat(players.findByPerson_IdAndEndReason(-1L, MembershipEndReason.CLAIMED))
                .hasSize(1);

        assertThat(teamPlayersReadOneByOne()).isZero();
    }

    private long teamPlayersReadOneByOne() {
        return jdbc.queryForObject(
                "SELECT pg_stat_get_xact_tuples_returned('league_team_player'::regclass)", Long.class);
    }
}
