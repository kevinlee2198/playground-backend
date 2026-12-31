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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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

    @ParameterizedTest
    @Tag("conventions")
    @CsvSource(delimiter = '|', quoteCharacter = '"', textBlock = """
            fk_game_result_stated_winner              | confirmed_at, stated, stated_winner_side_id     | NOW(), 'FORFEIT', :other
            fk_game_result_reported_side              | reported_by_id, reported_side_id, reported_at   | :user, :other, NOW()
            game_result_report_is_whole               | reported_by_id, reported_at                     | :user, NOW()
            game_result_confirmer_has_a_moment        | objected_at, confirmed_by_id                    | NOW(), :user
            game_result_winner_is_stated              | confirmed_at, stated_winner_side_id             | NOW(), :side
            game_result_not_counted_has_a_winner      | stated                                          | 'WON_NOT_COUNTED'
            game_result_forfeit_is_confirmed          | stated                                          | 'FORFEIT'
            game_result_says_something                | created_by                                      | NULL
            """)
    void aRowThatDoesNotFitTogether_isRefused(String constraint, String columns, String values) {
        assertThatThrownBy(() -> insertInto("game_result (id", columns, values))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasStackTraceContaining(constraint);
    }

    @ParameterizedTest
    @Tag("conventions")
    @CsvSource(delimiter = '|', quoteCharacter = '"', textBlock = """
            fk_game_change_side                | action, side_id   | 'WINNER_STATED', :other
            game_change_action_known           | action            | 'SOMETHING'
            game_change_note_length            | action, note      | 'RESULT_OBJECTED', repeat('x', 1001)
            game_change_note_has_a_place       | action, note      | 'SCORE_SET', 'why'
            game_change_reopening_has_a_reason | action            | 'RESULT_REOPENED'
            """)
    void aLineOfTheHistoryThatDoesNotFitTogether_isRefused(String constraint, String columns, String values) {
        assertThatThrownBy(() -> insertInto("game_change (game_id", "changed_at, " + columns, "NOW(), " + values))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasStackTraceContaining(constraint);
    }

    private void insertInto(String tableAndGameColumn, String columns, String values) {
        String withIds = values.replace(":side", insertSide(gameId).toString())
                .replace(":other", insertSide(insertGame()).toString())
                .replace(":user", REPORTER_ID.toString());
        jdbc.execute("INSERT INTO %s, %s) VALUES (%d, %s)".formatted(tableAndGameColumn, columns, gameId, withIds));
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

    private GameResult newResult(Long id) {
        GameResult result = new GameResult(id);
        result.confirm(REPORTER_ID, Instant.parse("2026-04-19T18:00:00Z"));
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
}
