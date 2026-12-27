package com.wilton.playground.league.competition.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class SeasonRepositoryTest extends AbstractDataJpaTest {

    private static final Long CREATOR_ID = 70L;

    @Autowired
    private SeasonRepository seasonRepository;

    @Autowired
    private EntityManager entityManager;

    private Long leagueId;
    private Long otherLeagueId;

    @BeforeEach
    void setUp() {
        insertUser(CREATOR_ID);
        Long orgId = insertOrganization(CREATOR_ID, "season-org");
        leagueId = insertLeague(orgId, CREATOR_ID, insertChatRoom("season-room-1"), "season-league-1");
        otherLeagueId = insertLeague(orgId, CREATOR_ID, insertChatRoom("season-room-2"), "season-league-2");
        entityManager.flush();
        entityManager.clear();
    }

    @Nested
    class FindByIdAndLeagueId {

        @Test
        void returnsSeasonOfThatLeague() {
            Long seasonId = insertSeason(leagueId, "Season 1");
            entityManager.flush();
            entityManager.clear();

            assertThat(seasonRepository.findByIdAndLeagueId(seasonId, leagueId))
                    .hasValueSatisfying(season -> assertThat(season.getId()).isEqualTo(seasonId));
        }

        @Test
        void returnsEmptyForAnotherLeaguesSeason() {
            Long seasonId = insertSeason(otherLeagueId, "Other Season");
            entityManager.flush();
            entityManager.clear();

            assertThat(seasonRepository.findByIdAndLeagueId(seasonId, leagueId)).isEmpty();
        }

        @Test
        void returnsEmptyForUnknownId() {
            assertThat(seasonRepository.findByIdAndLeagueId(-1L, leagueId)).isEmpty();
        }
    }

    private void insertUser(Long id) {
        entityManager
                .createNativeQuery(
                        "INSERT INTO playground_user (id, keycloak_sub, username, first_name, last_name, locale) "
                                + "VALUES (:id, :sub, :username, 'Test', 'User', 'en')")
                .setParameter("id", id)
                .setParameter("sub", "season-sub-" + id)
                .setParameter("username", "seasonuser" + id)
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
}
