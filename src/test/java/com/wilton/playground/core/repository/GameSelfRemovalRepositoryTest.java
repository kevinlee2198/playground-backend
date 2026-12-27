package com.wilton.playground.core.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.core.domain.GameSelfRemoval;
import com.wilton.playground.core.domain.GameUserId;
import jakarta.persistence.EntityManager;
import java.util.List;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

class GameSelfRemovalRepositoryTest extends AbstractDataJpaTest {

    private static final long FIRST_USER_ID = 91L;
    private static final long SECOND_USER_ID = 92L;
    private static final long THIRD_USER_ID = 93L;

    @Autowired
    private GameSelfRemovalRepository gameSelfRemovalRepository;

    @Autowired
    private EntityManager entityManager;

    private long gameId;
    private long otherGameId;

    @BeforeEach
    void setUp() {
        insertUser(FIRST_USER_ID);
        insertUser(SECOND_USER_ID);
        insertUser(THIRD_USER_ID);
        gameId = insertGame();
        otherGameId = insertGame();
        entityManager.flush();
        entityManager.clear();
    }

    @Test
    void save_newRow_issuesOneInsertAndNoSelect() {
        Statistics stats = entityManager
                .getEntityManagerFactory()
                .unwrap(SessionFactory.class)
                .getStatistics();
        boolean statsWereEnabled = stats.isStatisticsEnabled();
        stats.setStatisticsEnabled(true);
        stats.clear();
        try {
            gameSelfRemovalRepository.save(new GameSelfRemoval(gameId, FIRST_USER_ID));
            entityManager.flush();

            assertThat(stats.getEntityInsertCount()).isEqualTo(1);
            assertThat(stats.getEntityLoadCount()).isZero();
            assertThat(stats.getPrepareStatementCount()).isEqualTo(1);
        } finally {
            stats.setStatisticsEnabled(statsWereEnabled);
        }
    }

    @Test
    void save_sameKeyTwice_failsOnThePrimaryKey() {
        gameSelfRemovalRepository.saveAndFlush(new GameSelfRemoval(gameId, FIRST_USER_ID));
        entityManager.clear();

        assertThatThrownBy(() -> gameSelfRemovalRepository.saveAndFlush(new GameSelfRemoval(gameId, FIRST_USER_ID)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("game_self_removal_pkey");
    }

    @Test
    void findUserIdsInGame_returnsOnlyThatGamesRowsAmongTheIds() {
        saveRows(
                new GameSelfRemoval(gameId, FIRST_USER_ID),
                new GameSelfRemoval(gameId, SECOND_USER_ID),
                new GameSelfRemoval(otherGameId, THIRD_USER_ID));

        assertThat(gameSelfRemovalRepository.findUserIdsInGame(gameId, List.of(FIRST_USER_ID, THIRD_USER_ID)))
                .containsExactly(FIRST_USER_ID);
    }

    @Test
    void findById_GameIdIn_returnsRowsOfThoseGames() {
        long thirdGameId = insertGame();
        saveRows(
                new GameSelfRemoval(gameId, FIRST_USER_ID),
                new GameSelfRemoval(otherGameId, SECOND_USER_ID),
                new GameSelfRemoval(thirdGameId, FIRST_USER_ID));

        assertThat(gameSelfRemovalRepository.findById_GameIdIn(List.of(gameId, otherGameId)))
                .extracting(GameSelfRemoval::getId)
                .containsExactlyInAnyOrder(
                        new GameUserId(gameId, FIRST_USER_ID), new GameUserId(otherGameId, SECOND_USER_ID));
    }

    @Test
    void deleteForGameAndUser_deletesOneRow() {
        saveRows(
                new GameSelfRemoval(gameId, FIRST_USER_ID),
                new GameSelfRemoval(gameId, SECOND_USER_ID),
                new GameSelfRemoval(otherGameId, FIRST_USER_ID));

        int deleted = gameSelfRemovalRepository.deleteForGameAndUser(gameId, FIRST_USER_ID);

        assertThat(deleted).isEqualTo(1);
        assertThat(gameSelfRemovalRepository.findAll())
                .extracting(GameSelfRemoval::getId)
                .containsExactlyInAnyOrder(
                        new GameUserId(gameId, SECOND_USER_ID), new GameUserId(otherGameId, FIRST_USER_ID));
    }

    private void saveRows(GameSelfRemoval... rows) {
        gameSelfRemovalRepository.saveAll(List.of(rows));
        entityManager.flush();
        entityManager.clear();
    }

    private void insertUser(long id) {
        entityManager
                .createNativeQuery("INSERT INTO playground_user (id, keycloak_sub, username, locale) "
                        + "VALUES (:id, :sub, :username, 'en')")
                .setParameter("id", id)
                .setParameter("sub", "self-removal-sub-" + id)
                .setParameter("username", "selfremoval" + id)
                .executeUpdate();
    }

    private long insertGame() {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO game (sport_type, game_status, start_date, time_zone) "
                                + "VALUES ('TENNIS', 'SCHEDULED', NOW(), 'UTC') RETURNING id")
                        .getSingleResult())
                .longValue();
    }
}
