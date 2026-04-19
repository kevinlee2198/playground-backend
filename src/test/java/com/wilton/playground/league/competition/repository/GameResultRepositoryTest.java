package com.wilton.playground.league.competition.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.league.competition.domain.GameResult;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class GameResultRepositoryTest extends AbstractDataJpaTest {

    private static final Long REPORTER_ID = 30L;

    @Autowired
    private GameResultRepository gameResultRepository;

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
                    .unwrap(org.hibernate.SessionFactory.class)
                    .getStatistics();
            stats.setStatisticsEnabled(true);
            stats.clear();

            GameResult result = new GameResult();
            result.setId(gameId);
            result.setReportedById(REPORTER_ID);
            result.setReportedAt(Instant.parse("2026-04-19T18:00:00Z"));

            gameResultRepository.save(result);
            entityManager.flush();

            assertThat(stats.getEntityInsertCount()).isEqualTo(1);
            assertThat(stats.getEntityLoadCount()).isZero();
        }

        @Test
        void isNewFlipsToFalseAfterPersist() {
            GameResult result = new GameResult();
            result.setId(gameId);
            result.setReportedById(REPORTER_ID);
            result.setReportedAt(Instant.parse("2026-04-19T18:00:00Z"));

            assertThat(result.isNew()).isTrue();

            gameResultRepository.save(result);
            entityManager.flush();

            assertThat(result.isNew()).isFalse();
        }

        @Test
        void reloadedEntityHasIsNewFalse() {
            GameResult result = new GameResult();
            result.setId(gameId);
            result.setReportedById(REPORTER_ID);
            result.setReportedAt(Instant.parse("2026-04-19T18:00:00Z"));
            gameResultRepository.save(result);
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
            GameResult result = new GameResult();
            result.setId(gameId);
            result.setReportedById(REPORTER_ID);
            result.setReportedAt(Instant.parse("2026-04-19T18:00:00Z"));
            gameResultRepository.save(result);
            entityManager.flush();

            assertThat(result.getId()).isEqualTo(gameId);
        }

        @Test
        void deletingGameCascadesToGameResult() {
            GameResult result = new GameResult();
            result.setId(gameId);
            result.setReportedById(REPORTER_ID);
            result.setReportedAt(Instant.parse("2026-04-19T18:00:00Z"));
            gameResultRepository.save(result);
            entityManager.flush();
            entityManager.clear();

            entityManager
                    .createNativeQuery("DELETE FROM game WHERE id = :id")
                    .setParameter("id", gameId)
                    .executeUpdate();

            assertThat(gameResultRepository.findById(gameId)).isEmpty();
        }
    }

    @Nested
    class FindAllByIdIn {

        @Test
        void returnsOnlyMatchingIds() {
            Long otherGameId = insertGame();
            Long thirdGameId = insertGame();
            entityManager.flush();

            saveResult(gameId);
            saveResult(otherGameId);
            saveResult(thirdGameId);
            entityManager.flush();
            entityManager.clear();

            List<GameResult> results = gameResultRepository.findAllByIdIn(List.of(gameId, thirdGameId));

            assertThat(results).extracting(GameResult::getId).containsExactlyInAnyOrder(gameId, thirdGameId);
        }
    }

    private void saveResult(Long id) {
        GameResult result = new GameResult();
        result.setId(id);
        result.setReportedById(REPORTER_ID);
        result.setReportedAt(Instant.parse("2026-04-19T18:00:00Z"));
        gameResultRepository.save(result);
    }

    private void insertUser(Long id) {
        entityManager
                .createNativeQuery(
                        "INSERT INTO playground_user (id, keycloak_sub, username, first_name, last_name, locale) "
                                + "VALUES (:id, :sub, :username, 'Test', 'User', 'en')")
                .setParameter("id", id)
                .setParameter("sub", "gr-sub-" + id)
                .setParameter("username", "gruser" + id)
                .executeUpdate();
    }

    private Long insertGame() {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO game (sport_type, game_status, start_date) "
                                + "VALUES ('BASKETBALL', 'SCHEDULED', NOW()) RETURNING id")
                        .getSingleResult())
                .longValue();
    }
}
