package com.wilton.playground.statistic.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.statistic.domain.StatSheets;
import jakarta.persistence.EntityManager;
import java.util.Set;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.data.repository.support.Repositories;

class StatsDeleteForGameAndUsersTest extends AbstractDataJpaTest {

    private static final long ACCOUNT_A = 1L;
    private static final long ACCOUNT_B = 2L;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private ApplicationContext applicationContext;

    @ParameterizedTest
    @EnumSource
    void deleteForGameAndUsers_deletesOnlyThatAccountOnThatGame(StatCategory category) {
        String table = StatSheets.tableOf(category);
        insertUser(ACCOUNT_A, "account-a");
        insertUser(ACCOUNT_B, "account-b");
        long gameId = insertGame();
        long otherGameId = insertGame();
        insertStats(table, gameId, ACCOUNT_A);
        insertStats(table, gameId, ACCOUNT_B);
        insertStats(table, otherGameId, ACCOUNT_A);
        entityManager.flush();
        entityManager.clear();

        int deleted = repositoryOf(category).deleteForGameAndUsers(gameId, Set.of(ACCOUNT_A));

        assertThat(deleted).isEqualTo(1);
        assertThat(countStats(table, gameId, ACCOUNT_A)).isZero();
        assertThat(countStats(table, gameId, ACCOUNT_B)).isEqualTo(1);
        assertThat(countStats(table, otherGameId, ACCOUNT_A)).isEqualTo(1);
    }

    private StatisticRepository<?> repositoryOf(StatCategory category) {
        return (StatisticRepository<?>) new Repositories(applicationContext)
                .getRepositoryFor(StatSheets.entityOf(category))
                .orElseThrow();
    }

    private void insertUser(long id, String username) {
        entityManager
                .createNativeQuery("INSERT INTO playground_user (id, keycloak_sub, username, first_name, last_name, "
                        + "locale) VALUES (:id, :keycloakSub, :username, 'First', 'Last', 'en')")
                .setParameter("id", id)
                .setParameter("keycloakSub", "test-sub-" + id)
                .setParameter("username", username)
                .executeUpdate();
    }

    private long insertGame() {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO game (sport_type, game_status, start_date, time_zone) "
                                + "VALUES ('BASKETBALL', 'SCHEDULED', NOW(), 'UTC') RETURNING id")
                        .getSingleResult())
                .longValue();
    }

    private void insertStats(String table, long gameId, long userId) {
        entityManager
                .createNativeQuery("INSERT INTO " + table + " (game_id, user_id) VALUES (:gameId, :userId)")
                .setParameter("gameId", gameId)
                .setParameter("userId", userId)
                .executeUpdate();
    }

    private long countStats(String table, long gameId, long userId) {
        return ((Number) entityManager
                        .createNativeQuery(
                                "SELECT count(*) FROM " + table + " WHERE game_id = :gameId AND user_id = :userId")
                        .setParameter("gameId", gameId)
                        .setParameter("userId", userId)
                        .getSingleResult())
                .longValue();
    }
}
