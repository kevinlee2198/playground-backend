package com.wilton.playground.league.competition.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.common.repository.CommunityRows;
import com.wilton.playground.league.competition.domain.LeagueTeamPlayer;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

class LeagueTeamPlayerRepositoryTest extends AbstractDataJpaTest {

    private static final Long CAPTAIN = 61L;
    private static final Long OTHER = 62L;

    @Autowired
    private LeagueTeamPlayerRepository playerRepository;

    @Autowired
    private LeagueTeamRepository teamRepository;

    @Autowired
    private JdbcTemplate jdbc;

    private Long leagueId;
    private Long seasonId;

    @BeforeEach
    void aSeason() {
        account(CAPTAIN);
        account(OTHER);
        CommunityRows rows = new CommunityRows(jdbc);
        leagueId = rows.league(rows.organization(CAPTAIN, "Org"), CAPTAIN, "League");
        seasonId = rows.season(leagueId, "Season 1");
    }

    @Test
    void theTeamsSomebodyIsOn_areThoseOfNow_archivedOnesLeftOut() {
        Long captained = team(seasonId, "Captained");
        place(captained, CAPTAIN, true, false);
        Long playedFor = team(seasonId, "Played for");
        place(playedFor, CAPTAIN, false, false);
        place(playedFor, OTHER, true, false);
        Long left = team(seasonId, "Left");
        place(left, CAPTAIN, true, true);
        Long archived = team(seasonId, "Archived");
        place(archived, CAPTAIN, true, false);
        jdbc.update("update league_team set archived_at = now() where id = ?", archived);

        assertThat(playerRepository.findUserIdsOfCaptains(List.of(archived))).isEmpty();
        assertThat(playerRepository.findTeamIdsWhereCaptain(CAPTAIN)).containsExactly(captained);
        assertThat(playerRepository.findTeamIdsWherePlayer(CAPTAIN)).containsExactlyInAnyOrder(captained, playedFor);
        assertThat(playerRepository.findTeamIdsWherePlayer(List.of(playedFor, left), CAPTAIN))
                .containsExactly(playedFor);
        assertThat(playerRepository.findUserIdsOnTeam(playedFor)).containsExactlyInAnyOrder(CAPTAIN, OTHER);
        assertThat(playerRepository.findUserIdsOfCaptains(List.of(captained, playedFor, left)))
                .containsExactlyInAnyOrder(CAPTAIN, OTHER);
    }

    @Test
    void whoIsOnATeamOfTheLeague_isFoundInEverySeasonOfIt_andInNoOther() {
        CommunityRows rows = new CommunityRows(jdbc);
        Long spring = place(team(seasonId, "Reds"), OTHER, false, false);
        Long autumn = place(team(rows.season(leagueId, "Season 2"), "Reds"), OTHER, false, false);
        Long elsewhere = rows.league(rows.organization(CAPTAIN, "Other org"), CAPTAIN, "Other league");
        place(team(rows.season(elsewhere, "Season 1"), "Reds"), OTHER, false, false);

        assertThat(playerRepository.findActiveInLeague(personId(OTHER), leagueId))
                .extracting(LeagueTeamPlayer::getId)
                .containsExactlyInAnyOrder(spring, autumn);
    }

    @Test
    void aTeamHasOneCaptainAtATime() {
        Long teamId = team(seasonId, "Reds");
        place(teamId, CAPTAIN, true, true);
        place(teamId, CAPTAIN, true, false);

        assertThatThrownBy(() -> place(teamId, OTHER, true, false)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void aTeamIsFoundInItsOwnLeagueOnly_archivedOrNot() {
        Long teamId = team(seasonId, "Reds");
        jdbc.update("update league_team set archived_at = now() where id = ?", teamId);

        assertThat(teamRepository.findInLeague(teamId, leagueId)).isPresent();
        assertThat(teamRepository.findInLeague(teamId, -1L)).isEmpty();
        assertThat(teamRepository.findInLeague(-1L, leagueId)).isEmpty();
    }

    private void account(Long id) {
        jdbc.update(
                "insert into playground_user (id, keycloak_sub, username, first_name, last_name, locale)"
                        + " values (?, ?, ?, 'Test', 'User', 'en')",
                id,
                "team-player-" + id,
                "team-player-" + id);
        jdbc.update("insert into person (user_id) values (?)", id);
    }

    private Long personId(Long userId) {
        return jdbc.queryForObject("select id from person where user_id = ?", Long.class, userId);
    }

    private Long team(Long ofSeason, String name) {
        return jdbc.queryForObject(
                "insert into league_team (season_id, name) values (?, ?) returning id", Long.class, ofSeason, name);
    }

    private Long place(Long teamId, Long userId, boolean captain, boolean ended) {
        return jdbc.queryForObject(
                "insert into league_team_player (team_id, person_id, captain, joined_at, ended_at)"
                        + " values (?, ?, ?, now(), case when ? then now() end) returning id",
                Long.class,
                teamId,
                personId(userId),
                captain,
                ended);
    }
}
