package com.wilton.playground.core.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.core.domain.GameAddNotice;
import jakarta.persistence.EntityManager;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

class GameAddNoticeRepositoryTest extends AbstractDataJpaTest {

    private static final long FIRST_USER_ID = 91L;
    private static final long SECOND_USER_ID = 92L;
    private static final long THIRD_USER_ID = 93L;

    @Autowired
    private GameAddNoticeRepository gameAddNoticeRepository;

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
    void save_sameKeyTwice_failsOnThePrimaryKey() {
        gameAddNoticeRepository.saveAndFlush(new GameAddNotice(gameId, FIRST_USER_ID));
        entityManager.clear();

        assertThatThrownBy(() -> gameAddNoticeRepository.saveAndFlush(new GameAddNotice(gameId, FIRST_USER_ID)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("game_add_notice_pkey");
    }

    @Test
    void findUserIdsInGame_returnsOnlyThatGamesRows() {
        gameAddNoticeRepository.saveAll(List.of(
                new GameAddNotice(gameId, FIRST_USER_ID),
                new GameAddNotice(gameId, SECOND_USER_ID),
                new GameAddNotice(otherGameId, THIRD_USER_ID)));
        entityManager.flush();
        entityManager.clear();

        assertThat(gameAddNoticeRepository.findUserIdsInGame(gameId, List.of(FIRST_USER_ID, THIRD_USER_ID)))
                .containsExactly(FIRST_USER_ID);
    }

    private void insertUser(long id) {
        entityManager
                .createNativeQuery("INSERT INTO playground_user (id, keycloak_sub, username, locale) "
                        + "VALUES (:id, :sub, :username, 'en')")
                .setParameter("id", id)
                .setParameter("sub", "add-notice-sub-" + id)
                .setParameter("username", "addnotice" + id)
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
