package com.wilton.playground.core.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.core.domain.GameResult;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

class GameResultRepositoryTest extends AbstractDataJpaTest {

    private static final Long REPORTER_ID = 30L;

    @Autowired
    private GameResultRepository gameResultRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EntityManager entityManager;

    private Long gameId;

    @BeforeEach
    void setUp() {
        insertUser(REPORTER_ID);
        gameId = insertGame();
        entityManager.flush();
        entityManager.clear();
    }

    @Nested
    class PersistableContract {

        @Test
        void saveOfNewEntityIssuesSingleInsertNoSelect() {
            Statistics stats = entityManager
                    .getEntityManagerFactory()
                    .unwrap(SessionFactory.class)
                    .getStatistics();
            boolean statsWereEnabled = stats.isStatisticsEnabled();
            stats.setStatisticsEnabled(true);
            stats.clear();
            try {
                gameResultRepository.save(newResult(gameId));
                entityManager.flush();

                assertThat(stats.getEntityInsertCount()).isEqualTo(1);
                assertThat(stats.getEntityLoadCount()).isZero();
            } finally {
                stats.setStatisticsEnabled(statsWereEnabled);
            }
        }

        @Test
        void isNewFlipsToFalseAfterPersist() {
            GameResult result = newResult(gameId);

            assertThat(result.isNew()).isTrue();

            gameResultRepository.save(result);
            entityManager.flush();

            assertThat(result.isNew()).isFalse();
        }

        @Test
        void reloadedEntityHasIsNewFalse() {
            gameResultRepository.save(newResult(gameId));
            entityManager.flush();
            entityManager.clear();

            GameResult reloaded = gameResultRepository.findById(gameId).orElseThrow();

            assertThat(reloaded.isNew()).isFalse();
        }
    }

    @Nested
    class SharedPrimaryKey {

        @Test
        void idEqualsGameId() {
            GameResult result = gameResultRepository.save(newResult(gameId));
            entityManager.flush();

            assertThat(result.getId()).isEqualTo(gameId);
        }

        @Test
        void deletingGameCascadesToGameResult() {
            gameResultRepository.save(newResult(gameId));
            entityManager.flush();
            entityManager.clear();

            entityManager
                    .createNativeQuery("DELETE FROM game WHERE id = :id")
                    .setParameter("id", gameId)
                    .executeUpdate();

            assertThat(gameResultRepository.findById(gameId)).isEmpty();
        }
    }

    @Test
    @Tag("conventions")
    void aForfeitWinnerFromAnotherGame_isRefused() {
        insertGameResult(gameId, false, insertSide(insertGame()));

        assertThatThrownBy(() -> jdbc.execute("SET CONSTRAINTS ALL IMMEDIATE"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasStackTraceContaining("fk_game_result_forfeit_winner");
    }

    @Nested
    class FindAllByIdIn {

        @Test
        void returnsOnlyMatchingIds() {
            Long otherGameId = insertGame();
            Long thirdGameId = insertGame();
            entityManager.flush();

            gameResultRepository.save(newResult(gameId));
            gameResultRepository.save(newResult(otherGameId));
            gameResultRepository.save(newResult(thirdGameId));
            entityManager.flush();
            entityManager.clear();

            List<GameResult> results = gameResultRepository.findAllByIdIn(List.of(gameId, thirdGameId));

            assertThat(results).extracting(GameResult::getId).containsExactlyInAnyOrder(gameId, thirdGameId);
        }
    }

    @Nested
    class FindIdsByIdIn {

        @Test
        void returnsTheAskedIdsThatHaveAResult_confirmedOrNot() {
            Long confirmedGameId = insertGame();
            Long withoutResultGameId = insertGame();
            Long notAskedGameId = insertGame();
            insertGameResult(gameId, false, null);
            insertGameResult(confirmedGameId, true, null);
            insertGameResult(notAskedGameId, true, null);

            assertThat(gameResultRepository.findIdsByIdIn(List.of(gameId, confirmedGameId, withoutResultGameId)))
                    .containsExactlyInAnyOrder(gameId, confirmedGameId);
        }
    }

    private GameResult newResult(Long id) {
        GameResult result = new GameResult();
        result.setId(id);
        result.setReportedById(REPORTER_ID);
        result.setReportedAt(Instant.parse("2026-04-19T18:00:00Z"));
        return result;
    }

    private void insertUser(Long id) {
        jdbc.update(
                "INSERT INTO playground_user (id, keycloak_sub, username, first_name, last_name, locale) "
                        + "VALUES (?, ?, ?, 'Test', 'User', 'en')",
                id,
                "gr-sub-" + id,
                "gruser" + id);
    }

    private Long insertGame() {
        return jdbc.queryForObject(
                "INSERT INTO game (sport_type, game_status, start_date, time_zone) "
                        + "VALUES ('BASKETBALL', 'SCHEDULED', NOW(), 'UTC') RETURNING id",
                Long.class);
    }

    private Long insertSide(Long aGameId) {
        return jdbc.queryForObject(
                "INSERT INTO game_side (game_id, side_number) VALUES (?, 1) RETURNING id", Long.class, aGameId);
    }

    private void insertGameResult(Long aGameId, boolean confirmed, Long forfeitWinnerSideId) {
        jdbc.update(
                "INSERT INTO game_result (id, reported_by_id, reported_at, confirmed_at, forfeit_winner_side_id) "
                        + "VALUES (?, ?, NOW(), " + (confirmed ? "NOW()" : "NULL") + ", ?)",
                aGameId,
                REPORTER_ID,
                forfeitWinnerSideId);
    }
}
