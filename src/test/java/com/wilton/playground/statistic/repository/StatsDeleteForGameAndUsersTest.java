package com.wilton.playground.statistic.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import jakarta.persistence.EntityManager;
import java.util.Collection;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

class StatsDeleteForGameAndUsersTest extends AbstractDataJpaTest {

    private static final long ACCOUNT_A = 1L;
    private static final long ACCOUNT_B = 2L;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private ApplicationContext applicationContext;

    @FunctionalInterface
    private interface DeleteForGameAndUsers<R> {
        int apply(R repository, Long gameId, Collection<Long> userIds);
    }

    private record StatsTable<R>(String name, Class<R> repositoryType, DeleteForGameAndUsers<R> delete) {

        int deleteFor(ApplicationContext context, Long gameId, Collection<Long> userIds) {
            return delete.apply(context.getBean(repositoryType), gameId, userIds);
        }

        @Override
        public String toString() {
            return name;
        }
    }

    static Stream<StatsTable<?>> statsTables() {
        return Stream.of(
                new StatsTable<>(
                        "basketball_stats",
                        BasketballStatsRepository.class,
                        BasketballStatsRepository::deleteForGameAndUsers),
                new StatsTable<>(
                        "pickleball_stats",
                        PickleballStatsRepository.class,
                        PickleballStatsRepository::deleteForGameAndUsers),
                new StatsTable<>(
                        "tennis_stats", TennisStatsRepository.class, TennisStatsRepository::deleteForGameAndUsers),
                new StatsTable<>(
                        "volleyball_stats",
                        VolleyballStatsRepository.class,
                        VolleyballStatsRepository::deleteForGameAndUsers),
                new StatsTable<>(
                        "football_offensive_stats",
                        FootballOffensiveStatsRepository.class,
                        FootballOffensiveStatsRepository::deleteForGameAndUsers),
                new StatsTable<>(
                        "football_defensive_stats",
                        FootballDefensiveStatsRepository.class,
                        FootballDefensiveStatsRepository::deleteForGameAndUsers),
                new StatsTable<>(
                        "football_special_teams_stats",
                        FootballSpecialTeamsStatsRepository.class,
                        FootballSpecialTeamsStatsRepository::deleteForGameAndUsers),
                new StatsTable<>(
                        "baseball_batting_stats",
                        BaseballBattingStatsRepository.class,
                        BaseballBattingStatsRepository::deleteForGameAndUsers),
                new StatsTable<>(
                        "baseball_pitching_stats",
                        BaseballPitchingStatsRepository.class,
                        BaseballPitchingStatsRepository::deleteForGameAndUsers),
                new StatsTable<>(
                        "baseball_fielding_stats",
                        BaseballFieldingStatsRepository.class,
                        BaseballFieldingStatsRepository::deleteForGameAndUsers));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("statsTables")
    void deleteForGameAndUsers_deletesOnlyThatAccountOnThatGame(StatsTable<?> table) {
        insertUser(ACCOUNT_A, "account-a");
        insertUser(ACCOUNT_B, "account-b");
        long gameId = insertGame();
        long otherGameId = insertGame();
        insertStats(table, gameId, ACCOUNT_A);
        insertStats(table, gameId, ACCOUNT_B);
        insertStats(table, otherGameId, ACCOUNT_A);
        entityManager.flush();
        entityManager.clear();

        int deleted = table.deleteFor(applicationContext, gameId, Set.of(ACCOUNT_A));

        assertThat(deleted).isEqualTo(1);
        assertThat(countStats(table, gameId, ACCOUNT_A)).isZero();
        assertThat(countStats(table, gameId, ACCOUNT_B)).isEqualTo(1);
        assertThat(countStats(table, otherGameId, ACCOUNT_A)).isEqualTo(1);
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

    private void insertStats(StatsTable<?> table, long gameId, long userId) {
        entityManager
                .createNativeQuery("INSERT INTO " + table.name() + " (game_id, user_id) VALUES (:gameId, :userId)")
                .setParameter("gameId", gameId)
                .setParameter("userId", userId)
                .executeUpdate();
    }

    private long countStats(StatsTable<?> table, long gameId, long userId) {
        return ((Number) entityManager
                        .createNativeQuery("SELECT count(*) FROM " + table.name()
                                + " WHERE game_id = :gameId AND user_id = :userId")
                        .setParameter("gameId", gameId)
                        .setParameter("userId", userId)
                        .getSingleResult())
                .longValue();
    }
}
