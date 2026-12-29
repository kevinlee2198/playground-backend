package com.wilton.playground.league.competition.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.common.repository.CommunityRows;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class SeasonRepositoryTest extends AbstractDataJpaTest {

    private static final Long CREATOR_ID = 70L;

    @Autowired
    private SeasonRepository seasonRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EntityManager entityManager;

    private Long leagueId;
    private Long otherLeagueId;

    @BeforeEach
    void setUp() {
        insertUser(CREATOR_ID);
        CommunityRows rows = new CommunityRows(jdbc);
        Long orgId = rows.organization(CREATOR_ID, "Test Org");
        leagueId = rows.league(orgId, CREATOR_ID, "Test League");
        otherLeagueId = rows.league(orgId, CREATOR_ID, "Other League");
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
