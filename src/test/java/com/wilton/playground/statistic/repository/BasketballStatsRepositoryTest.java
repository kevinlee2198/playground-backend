package com.wilton.playground.statistic.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import jakarta.persistence.EntityManager;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class BasketballStatsRepositoryTest extends AbstractDataJpaTest {

    @Autowired
    private BasketballStatsRepository basketballStatsRepository;

    @Autowired
    private EntityManager entityManager;

    private long gameId;

    private static final long USER1 = 1L;
    private static final long USER2 = 2L;
    private static final long USER3 = 3L;

    @BeforeEach
    void setUp() {
        insertUser(USER1, "alice", "Alice", "Smith");
        insertUser(USER2, "bob", "Bob", "Jones");
        insertUser(USER3, "carol", "Carol", "White");

        gameId = insertGame();

        insertStats(gameId, USER1, 20);
        insertStats(gameId, USER2, 15);
        insertStats(gameId, USER3, 25);

        entityManager.flush();
        entityManager.clear();
    }

    @Test
    void deleteForGameAndUsers_deletesThoseUsersRowsOnThatGameOnly() {
        long game2Id = insertGame();
        insertStats(game2Id, USER1, 8);
        entityManager.flush();
        entityManager.clear();

        int deleted = basketballStatsRepository.deleteForGameAndUsers(gameId, Set.of(USER1, USER2));

        assertThat(deleted).isEqualTo(2);
        assertThat(basketballStatsRepository.findByGame_IdAndUser_Id(gameId, USER1))
                .isEmpty();
        assertThat(basketballStatsRepository.findByGame_IdAndUser_Id(gameId, USER2))
                .isEmpty();
        assertThat(basketballStatsRepository.findByGame_IdAndUser_Id(gameId, USER3))
                .isPresent();
        assertThat(basketballStatsRepository.findByGame_IdAndUser_Id(game2Id, USER1))
                .isPresent();
    }

    private void insertUser(Long id, String username, String firstName, String lastName) {
        entityManager
                .createNativeQuery(
                        "INSERT INTO playground_user (id, keycloak_sub, username, first_name, last_name, locale) "
                                + "VALUES (:id, :keycloakSub, :username, :firstName, :lastName, 'en')")
                .setParameter("id", id)
                .setParameter("keycloakSub", "test-sub-" + id)
                .setParameter("username", username)
                .setParameter("firstName", firstName)
                .setParameter("lastName", lastName)
                .executeUpdate();
    }

    private long insertGame() {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO game (sport_type, game_status, start_date) "
                                + "VALUES ('BASKETBALL', 'SCHEDULED', NOW()) RETURNING id")
                        .getSingleResult())
                .longValue();
    }

    private void insertStats(long gameId, long userId, int points) {
        entityManager
                .createNativeQuery("INSERT INTO basketball_stats (game_id, user_id, points) "
                        + "VALUES (:gameId, :userId, :points)")
                .setParameter("gameId", gameId)
                .setParameter("userId", userId)
                .setParameter("points", points)
                .executeUpdate();
    }
}
