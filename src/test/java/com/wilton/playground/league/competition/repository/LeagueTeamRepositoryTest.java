package com.wilton.playground.league.competition.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.common.repository.CommunityRows;
import com.wilton.playground.common.repository.MembershipRows;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import org.hibernate.query.NativeQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class LeagueTeamRepositoryTest extends AbstractDataJpaTest {

    private static final Long CREATOR_ID = 60L;
    private static final Long CAPTAIN_ID = 61L;

    @Autowired
    private LeagueTeamRepository leagueTeamRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EntityManager entityManager;

    private Long leagueId;
    private Long seasonId;

    @BeforeEach
    void setUp() {
        insertUser(CREATOR_ID, "creator");
        insertUser(CAPTAIN_ID, "captain");
        leagueId = insertLeague();
        seasonId = insertSeason(leagueId, "Season 1");
        entityManager.flush();
        entityManager.clear();
    }

    @Nested
    class FindIdsWhereCaptain {

        @Test
        void findIdsWhereCaptain_activeMember_returnsTeam() {
            Long teamId = insertLeagueTeam(seasonId, "Hawks", CAPTAIN_ID, null);
            insertMembership(leagueId, CAPTAIN_ID, null);
            entityManager.flush();
            entityManager.clear();

            assertThat(leagueTeamRepository.findIdsWhereCaptain(CAPTAIN_ID)).containsExactly(teamId);
        }

        @Test
        void findIdsWhereCaptain_departedMember_excludesTeam() {
            insertLeagueTeam(seasonId, "Hawks", CAPTAIN_ID, null);
            insertMembership(leagueId, CAPTAIN_ID, Instant.parse("2026-04-01T00:00:00Z"));
            entityManager.flush();
            entityManager.clear();

            assertThat(leagueTeamRepository.findIdsWhereCaptain(CAPTAIN_ID)).isEmpty();
        }

        @Test
        void findIdsWhereCaptain_memberOfOtherLeagueOnly_excludesTeam() {
            Long otherLeagueId = insertLeague();
            insertLeagueTeam(seasonId, "Hawks", CAPTAIN_ID, null);
            insertMembership(otherLeagueId, CAPTAIN_ID, null);
            entityManager.flush();
            entityManager.clear();

            assertThat(leagueTeamRepository.findIdsWhereCaptain(CAPTAIN_ID)).isEmpty();
        }

        @Test
        void findIdsWhereCaptain_archivedTeam_excluded() {
            insertLeagueTeam(seasonId, "Hawks", CAPTAIN_ID, Instant.parse("2026-04-01T00:00:00Z"));
            insertMembership(leagueId, CAPTAIN_ID, null);
            entityManager.flush();
            entityManager.clear();

            assertThat(leagueTeamRepository.findIdsWhereCaptain(CAPTAIN_ID)).isEmpty();
        }
    }

    @Nested
    class FindIdsWherePlayer {

        @Test
        void returnsTheTeamsTheyPlayForNow() {
            Long playedForId = insertLeagueTeam(seasonId, "Played for", CREATOR_ID, null);
            insertPlace(playedForId, CAPTAIN_ID, null);
            Long leftId = insertLeagueTeam(seasonId, "Left", CREATOR_ID, null);
            insertPlace(leftId, CAPTAIN_ID, Instant.parse("2026-04-01T00:00:00Z"));
            Long archivedId = insertLeagueTeam(seasonId, "Archived", CREATOR_ID, Instant.parse("2026-04-01T00:00:00Z"));
            insertPlace(archivedId, CAPTAIN_ID, null);
            insertLeagueTeam(seasonId, "Only led", CAPTAIN_ID, null);
            entityManager.flush();
            entityManager.clear();

            assertThat(leagueTeamRepository.findIdsWherePlayer(CAPTAIN_ID)).containsExactly(playedForId);
        }
    }

    @Nested
    class FindIdsWhereCaptainOrPlayer {

        @Test
        void returnsTheTeamsTheyLeadOrPlayForNow_amongTheTeamsAsked() {
            Long ledId = insertLeagueTeam(seasonId, "Led", CAPTAIN_ID, null);
            Long playedForId = insertLeagueTeam(seasonId, "Played for", CREATOR_ID, null);
            insertPlace(playedForId, CAPTAIN_ID, null);
            Long leftId = insertLeagueTeam(seasonId, "Left", CREATOR_ID, null);
            insertPlace(leftId, CAPTAIN_ID, Instant.parse("2026-04-01T00:00:00Z"));
            Long notTheirsId = insertLeagueTeam(seasonId, "Not theirs", CREATOR_ID, null);
            insertPlace(notTheirsId, CREATOR_ID, null);
            insertLeagueTeam(seasonId, "Not asked", CAPTAIN_ID, null);
            entityManager.flush();
            entityManager.clear();

            assertThat(leagueTeamRepository.findIdsWhereCaptainOrPlayer(
                            List.of(ledId, playedForId, leftId, notTheirsId), CAPTAIN_ID))
                    .containsExactlyInAnyOrder(ledId, playedForId);
        }
    }

    @Nested
    class FindByCaptainUserIdAndSeasonIdIn {

        @Test
        void findByCaptainUserIdAndSeasonIdIn_returnsOnlyThatLeaguesTeams() {
            Long otherLeagueId = insertLeague();
            Long otherSeasonId = insertSeason(otherLeagueId, "Other Season");
            Long hawksId = insertLeagueTeam(seasonId, "Hawks", CAPTAIN_ID, null);
            insertLeagueTeam(seasonId, "Owls", CREATOR_ID, null);
            insertLeagueTeam(otherSeasonId, "Eagles", CAPTAIN_ID, null);
            entityManager.flush();
            entityManager.clear();

            assertThat(leagueTeamRepository.findByCaptainUserIdAndSeasonIdIn(CAPTAIN_ID, List.of(seasonId)))
                    .extracting(LeagueTeam::getId)
                    .containsExactly(hawksId);
        }
    }

    @Nested
    class FindInLeague {

        @Test
        void returnsTeamFromAnySeasonOfTheLeague() {
            Long newerSeasonId = insertSeason(leagueId, "Season 2");
            Long teamId = insertLeagueTeam(seasonId, "Hawks", CAPTAIN_ID, null);
            insertLeagueTeam(newerSeasonId, "Owls", CAPTAIN_ID, null);
            entityManager.flush();
            entityManager.clear();

            assertThat(leagueTeamRepository.findInLeague(teamId, leagueId))
                    .hasValueSatisfying(team -> assertThat(team.getId()).isEqualTo(teamId));
        }

        @Test
        void returnsArchivedTeam() {
            Long teamId = insertLeagueTeam(seasonId, "Hawks", CAPTAIN_ID, Instant.parse("2026-04-01T00:00:00Z"));
            entityManager.flush();
            entityManager.clear();

            assertThat(leagueTeamRepository.findInLeague(teamId, leagueId))
                    .hasValueSatisfying(team -> assertThat(team.getId()).isEqualTo(teamId));
        }

        @Test
        void returnsEmptyForTeamInAnotherLeague() {
            Long otherLeagueId = insertLeague();
            Long otherSeasonId = insertSeason(otherLeagueId, "Other Season");
            Long teamId = insertLeagueTeam(otherSeasonId, "Eagles", CAPTAIN_ID, null);
            entityManager.flush();
            entityManager.clear();

            assertThat(leagueTeamRepository.findInLeague(teamId, leagueId)).isEmpty();
        }

        @Test
        void returnsEmptyForUnknownId() {
            assertThat(leagueTeamRepository.findInLeague(-1L, leagueId)).isEmpty();
        }
    }

    private void insertUser(Long id, String username) {
        entityManager
                .createNativeQuery(
                        "INSERT INTO playground_user (id, keycloak_sub, username, first_name, last_name, locale) "
                                + "VALUES (:id, :sub, :username, 'Test', 'User', 'en')")
                .setParameter("id", id)
                .setParameter("sub", "lt-sub-" + id)
                .setParameter("username", "lt-" + username)
                .executeUpdate();
        jdbc.update("INSERT INTO person (user_id) VALUES (?)", id);
    }

    private Long insertLeague() {
        CommunityRows rows = new CommunityRows(jdbc);
        return rows.league(rows.organization(CREATOR_ID, "Test Org"), CREATOR_ID, "Test League");
    }

    private Long insertSeason(Long leagueId, String name) {
        return ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO season (league_id, name) VALUES (:leagueId, :name) RETURNING id")
                        .setParameter("leagueId", leagueId)
                        .setParameter("name", name)
                        .getSingleResult())
                .longValue();
    }

    private Long insertLeagueTeam(Long seasonId, String name, Long captainUserId, Instant archivedAt) {
        NativeQuery<?> query = entityManager
                .createNativeQuery("INSERT INTO league_team (season_id, name, captain_user_id, archived_at) "
                        + "VALUES (:seasonId, :name, :captainUserId, :archivedAt) RETURNING id")
                .unwrap(NativeQuery.class);
        query.setParameter("seasonId", seasonId);
        query.setParameter("name", name);
        query.setParameter("captainUserId", captainUserId);
        query.setParameter("archivedAt", archivedAt, Instant.class);
        return ((Number) query.getSingleResult()).longValue();
    }

    private void insertPlace(Long teamId, Long userId, Instant removedAt) {
        NativeQuery<?> query = entityManager
                .createNativeQuery("INSERT INTO league_team_roster (team_id, person_id, removed_at) "
                        + "VALUES (:teamId, (SELECT id FROM person WHERE user_id = :userId), :removedAt)")
                .unwrap(NativeQuery.class);
        query.setParameter("teamId", teamId);
        query.setParameter("userId", userId);
        query.setParameter("removedAt", removedAt, Instant.class);
        query.executeUpdate();
    }

    private void insertMembership(Long leagueId, Long userId, Instant endedAt) {
        new MembershipRows(jdbc).add(leagueId, userId, "MEMBER", Instant.parse("2026-01-01T00:00:00Z"), endedAt);
    }
}
