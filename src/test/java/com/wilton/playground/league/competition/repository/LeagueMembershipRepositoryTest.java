package com.wilton.playground.league.competition.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.league.competition.domain.LeagueMembership;
import com.wilton.playground.league.competition.domain.LeagueRole;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class LeagueMembershipRepositoryTest extends AbstractDataJpaTest {

    private static final Long CREATOR_ID = 40L;
    private static final Long USER_A_ID = 41L;
    private static final Long USER_B_ID = 42L;

    @Autowired
    private LeagueMembershipRepository leagueMembershipRepository;

    @Autowired
    private EntityManager entityManager;

    private Long leagueId;

    @BeforeEach
    void setUp() {
        insertUser(CREATOR_ID, "creator");
        insertUser(USER_A_ID, "alice");
        insertUser(USER_B_ID, "bob");
        Long orgId = insertOrganization(CREATOR_ID, "mem-org");
        Long chatRoomId = insertChatRoom("mem-test-room");
        leagueId = insertLeague(orgId, CREATOR_ID, chatRoomId, "mem-test-league");
        entityManager.flush();
        entityManager.clear();
    }

    @Nested
    class ActivePartialUniqueIndex {

        @Test
        void duplicateActiveMembership_throwsPersistenceException() {
            leagueMembershipRepository.save(buildMembership(USER_A_ID, LeagueRole.ADMIN, null));
            entityManager.flush();

            leagueMembershipRepository.save(buildMembership(USER_A_ID, LeagueRole.MEMBER, null));

            assertThatThrownBy(entityManager::flush).isInstanceOf(PersistenceException.class);
        }

        @Test
        void departedPlusNewActive_coexist() {
            leagueMembershipRepository.save(
                    buildMembership(USER_A_ID, LeagueRole.MEMBER, Instant.parse("2026-03-01T00:00:00Z")));
            entityManager.flush();

            leagueMembershipRepository.save(buildMembership(USER_A_ID, LeagueRole.MEMBER, null));
            entityManager.flush();

            Optional<LeagueMembership> active =
                    leagueMembershipRepository.findByLeagueIdAndUserIdAndDepartedAtIsNull(leagueId, USER_A_ID);
            assertThat(active).isPresent();
            assertThat(active.get().getDepartedAt()).isNull();
        }
    }

    @Nested
    class CountActiveByRole {

        @Test
        void returnsOnlyActiveRowsOfMatchingRole() {
            leagueMembershipRepository.save(buildMembership(CREATOR_ID, LeagueRole.ADMIN, null));
            leagueMembershipRepository.save(buildMembership(USER_A_ID, LeagueRole.ADMIN, null));
            leagueMembershipRepository.save(
                    buildMembership(USER_B_ID, LeagueRole.ADMIN, Instant.parse("2026-04-01T00:00:00Z")));
            entityManager.flush();
            entityManager.clear();

            long activeAdmins =
                    leagueMembershipRepository.countByLeagueIdAndRoleAndDepartedAtIsNull(leagueId, LeagueRole.ADMIN);

            assertThat(activeAdmins).isEqualTo(2);
        }

        @Test
        void memberRoleDoesNotCountTowardAdminTally() {
            leagueMembershipRepository.save(buildMembership(CREATOR_ID, LeagueRole.ADMIN, null));
            leagueMembershipRepository.save(buildMembership(USER_A_ID, LeagueRole.MEMBER, null));
            entityManager.flush();
            entityManager.clear();

            long activeAdmins =
                    leagueMembershipRepository.countByLeagueIdAndRoleAndDepartedAtIsNull(leagueId, LeagueRole.ADMIN);

            assertThat(activeAdmins).isEqualTo(1);
        }
    }

    @Nested
    class ActiveListFinders {

        @Test
        void findByLeagueIdAndDepartedAtIsNull_returnsOnlyActiveRows() {
            leagueMembershipRepository.save(buildMembership(CREATOR_ID, LeagueRole.ADMIN, null));
            leagueMembershipRepository.save(buildMembership(USER_A_ID, LeagueRole.MEMBER, null));
            leagueMembershipRepository.save(
                    buildMembership(USER_B_ID, LeagueRole.MEMBER, Instant.parse("2026-04-01T00:00:00Z")));
            entityManager.flush();
            entityManager.clear();

            List<LeagueMembership> active = leagueMembershipRepository.findByLeagueIdAndDepartedAtIsNull(leagueId);

            assertThat(active).extracting(LeagueMembership::getUserId).containsExactlyInAnyOrder(CREATOR_ID, USER_A_ID);
        }

        @Test
        void findByLeagueIdAndRoleAndDepartedAtIsNull_returnsOnlyActiveRowsOfRole() {
            leagueMembershipRepository.save(buildMembership(CREATOR_ID, LeagueRole.ADMIN, null));
            leagueMembershipRepository.save(buildMembership(USER_A_ID, LeagueRole.MEMBER, null));
            leagueMembershipRepository.save(
                    buildMembership(USER_B_ID, LeagueRole.ADMIN, Instant.parse("2026-04-01T00:00:00Z")));
            entityManager.flush();
            entityManager.clear();

            List<LeagueMembership> admins =
                    leagueMembershipRepository.findByLeagueIdAndRoleAndDepartedAtIsNull(leagueId, LeagueRole.ADMIN);

            assertThat(admins).extracting(LeagueMembership::getUserId).containsExactly(CREATOR_ID);
        }
    }

    private LeagueMembership buildMembership(Long userId, LeagueRole role, Instant departedAt) {
        LeagueMembership m = new LeagueMembership();
        m.setLeagueId(leagueId);
        m.setUserId(userId);
        m.setRole(role);
        m.setDepartedAt(departedAt);
        return m;
    }

    private void insertUser(Long id, String username) {
        entityManager
                .createNativeQuery(
                        "INSERT INTO playground_user (id, keycloak_sub, username, first_name, last_name, locale) "
                                + "VALUES (:id, :sub, :username, 'Test', 'User', 'en')")
                .setParameter("id", id)
                .setParameter("sub", "lm-sub-" + id)
                .setParameter("username", "lm-" + username)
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
}
