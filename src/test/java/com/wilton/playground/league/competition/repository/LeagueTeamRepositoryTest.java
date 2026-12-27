package com.wilton.playground.league.competition.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import org.hibernate.query.NativeQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class LeagueTeamRepositoryTest extends AbstractDataJpaTest {

    private static final Long CREATOR_ID = 60L;
    private static final Long CAPTAIN_ID = 61L;

    @Autowired
    private LeagueTeamRepository leagueTeamRepository;

    @Autowired
    private EntityManager entityManager;

    private Long leagueId;
    private Long seasonId;

    @BeforeEach
    void setUp() {
        insertUser(CREATOR_ID, "creator");
        insertUser(CAPTAIN_ID, "captain");
        Long orgId = insertOrganization(CREATOR_ID, "team-org");
        Long chatRoomId = insertChatRoom("team-test-room");
        leagueId = insertLeague(orgId, CREATOR_ID, chatRoomId, "team-test-league");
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
            Long orgId = insertOrganization(CREATOR_ID, "team-org-2");
            Long otherChatRoomId = insertChatRoom("team-test-room-2");
            Long otherLeagueId = insertLeague(orgId, CREATOR_ID, otherChatRoomId, "team-test-league-2");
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
    class FindIdsWhereCaptainOrPlayer {

        @Test
        void returnsTheTeamsTheyLeadOrPlayForNow_amongTheTeamsAsked() {
            Long playerId = insertPlayer(leagueId, CAPTAIN_ID);
            Long ledId = insertLeagueTeam(seasonId, "Led", CAPTAIN_ID, null);
            Long playedForId = insertLeagueTeam(seasonId, "Played for", CREATOR_ID, null);
            insertRosterEntry(playedForId, playerId, null);
            Long leftId = insertLeagueTeam(seasonId, "Left", CREATOR_ID, null);
            insertRosterEntry(leftId, playerId, Instant.parse("2026-04-01T00:00:00Z"));
            Long notTheirsId = insertLeagueTeam(seasonId, "Not theirs", CREATOR_ID, null);
            insertRosterEntry(notTheirsId, insertPlayer(leagueId, CREATOR_ID), null);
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
            Long orgId = insertOrganization(CREATOR_ID, "team-org-3");
            Long otherChatRoomId = insertChatRoom("team-test-room-3");
            Long otherLeagueId = insertLeague(orgId, CREATOR_ID, otherChatRoomId, "team-test-league-3");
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
            Long orgId = insertOrganization(CREATOR_ID, "team-org-4");
            Long otherLeagueId =
                    insertLeague(orgId, CREATOR_ID, insertChatRoom("team-test-room-4"), "team-test-league-4");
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
    }

    private Long insertOrganization(Long createdById, String slug) {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO organization (slug, name, created_by_id) "
                                + "VALUES (:slug, 'Test Org', :createdById) RETURNING id")
                        .setParameter("slug", slug)
                        .setParameter("createdById", createdById)
                        .getSingleResult())
                .longValue();
    }

    private Long insertChatRoom(String name) {
        return ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO chat_room (name, room_type, last_message_date) VALUES (:name, 'GROUP', now()) RETURNING id")
                        .setParameter("name", name)
                        .getSingleResult())
                .longValue();
    }

    private Long insertLeague(Long orgId, Long createdById, Long chatRoomId, String slug) {
        return ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO league (organization_id, slug, name, sport_type, timezone, chat_room_id, created_by_id) "
                                        + "VALUES (:orgId, :slug, 'Test League', 'BASKETBALL', 'America/Los_Angeles', :chatRoomId, :createdById) RETURNING id")
                        .setParameter("orgId", orgId)
                        .setParameter("slug", slug)
                        .setParameter("chatRoomId", chatRoomId)
                        .setParameter("createdById", createdById)
                        .getSingleResult())
                .longValue();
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

    private Long insertPlayer(Long leagueId, Long userId) {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO league_player (league_id, user_id, display_name) "
                                + "VALUES (:leagueId, :userId, 'Player') RETURNING id")
                        .setParameter("leagueId", leagueId)
                        .setParameter("userId", userId)
                        .getSingleResult())
                .longValue();
    }

    private void insertRosterEntry(Long teamId, Long playerId, Instant removedAt) {
        NativeQuery<?> query = entityManager
                .createNativeQuery("INSERT INTO league_team_roster (team_id, player_id, removed_at) "
                        + "VALUES (:teamId, :playerId, :removedAt)")
                .unwrap(NativeQuery.class);
        query.setParameter("teamId", teamId);
        query.setParameter("playerId", playerId);
        query.setParameter("removedAt", removedAt, Instant.class);
        query.executeUpdate();
    }

    private void insertMembership(Long leagueId, Long userId, Instant departedAt) {
        NativeQuery<?> query = entityManager
                .createNativeQuery("INSERT INTO league_membership (league_id, user_id, role, departed_at) "
                        + "VALUES (:leagueId, :userId, 'MEMBER', :departedAt)")
                .unwrap(NativeQuery.class);
        query.setParameter("leagueId", leagueId);
        query.setParameter("userId", userId);
        query.setParameter("departedAt", departedAt, Instant.class);
        query.executeUpdate();
    }
}
