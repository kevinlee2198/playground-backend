package com.wilton.playground.league.competition.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.league.competition.domain.GameResult;
import com.wilton.playground.league.competition.domain.GameResultAudit;
import com.wilton.playground.league.competition.domain.GameResultAuditAction;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

class GameResultAuditRepositoryTest extends AbstractDataJpaTest {

    private static final Long ACTOR_ID = 41L;

    @Autowired
    private GameResultAuditRepository repository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbc;

    private Long gameId;

    @BeforeEach
    void setUp() {
        entityManager
                .createNativeQuery("INSERT INTO playground_user (id, keycloak_sub, username, first_name, last_name, "
                        + "locale) VALUES (:id, 'gra-sub', 'grauser', 'Test', 'User', 'en')")
                .setParameter("id", ACTOR_ID)
                .executeUpdate();
        gameId = insertGame();
        entityManager.flush();
    }

    @Test
    void save_persistsVoidRowWithSnapshot() {
        GameResult row = new GameResult();
        row.setReportedById(ACTOR_ID);
        row.setReportedAt(Instant.parse("2026-04-19T18:00:00Z"));
        Map<String, Object> snapshot = GameResultAudit.snapshotOf(row, null);

        repository.save(
                GameResultAudit.of(gameId, GameResultAuditAction.VOID, ACTOR_ID, "wrong score", null, snapshot));
        entityManager.flush();

        Map<String, Object> stored = jdbc.queryForMap(
                "SELECT action, reason, snapshot->>'reportedById' AS reported_by, snapshot->>'reportedAt' AS "
                        + "reported_at, jsonb_exists(snapshot, 'confirmedAt') AS has_confirmed, "
                        + "jsonb_exists(snapshot, 'confirmedById') AS has_confirmed_by, "
                        + "jsonb_exists(snapshot, 'winnerTeamInstanceId') AS has_winner FROM game_result_audit WHERE game_id = ?",
                gameId);
        assertThat(stored.get("action")).isEqualTo("VOID");
        assertThat(stored.get("reason")).isEqualTo("wrong score");
        assertThat(stored.get("reported_by")).isEqualTo(String.valueOf(ACTOR_ID));
        assertThat(stored.get("reported_at")).isEqualTo("2026-04-19T18:00:00Z");
        assertThat(stored.get("has_confirmed")).isEqualTo(false);
        assertThat(stored.get("has_confirmed_by")).isEqualTo(false);
        assertThat(stored.get("has_winner")).isEqualTo(false);
    }

    @Test
    void save_voidWithoutReason_violatesCheck() {
        assertThatThrownBy(() -> {
                    repository.save(
                            GameResultAudit.of(gameId, GameResultAuditAction.VOID, ACTOR_ID, null, null, Map.of()));
                    entityManager.flush();
                })
                .isInstanceOf(PersistenceException.class)
                .hasStackTraceContaining("game_result_audit_reason_chk");
    }

    @Test
    void insert_nonObjectSnapshot_violatesCheck() {
        assertThatThrownBy(() -> jdbc.update(
                        "INSERT INTO game_result_audit (game_id, action, actor_id, snapshot) VALUES (?, 'DISPUTE', ?, '[]'::jsonb)",
                        gameId,
                        ACTOR_ID))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasStackTraceContaining("game_result_audit_snapshot_chk");
    }

    @Test
    void deletingASide_nullsAuditWinner() {
        Long sideId = ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO game_side (game_id, side_number) VALUES (:gameId, 1) RETURNING id")
                        .setParameter("gameId", gameId)
                        .getSingleResult())
                .longValue();
        repository.save(GameResultAudit.of(gameId, GameResultAuditAction.UNFINALIZE, ACTOR_ID, null, sideId, Map.of()));
        entityManager.flush();

        entityManager
                .createNativeQuery("DELETE FROM game_side WHERE id = :id")
                .setParameter("id", sideId)
                .executeUpdate();

        List<Map<String, Object>> rows =
                jdbc.queryForList("SELECT winner_side_id FROM game_result_audit WHERE game_id = ?", gameId);
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).get("winner_side_id")).isNull();
    }

    @Test
    @Tag("conventions")
    void aWinnerFromAnotherGame_isRefused() {
        Long side = jdbc.queryForObject(
                "INSERT INTO game_side (game_id, side_number) VALUES (?, 1) RETURNING id", Long.class, insertGame());

        assertThatThrownBy(() -> jdbc.update(
                        "INSERT INTO game_result_audit (game_id, action, actor_id, winner_side_id, snapshot)"
                                + " VALUES (?, 'DISPUTE', ?, ?, '{}'::jsonb)",
                        gameId,
                        ACTOR_ID,
                        side))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasStackTraceContaining("fk_game_result_audit_winner");
    }

    @Test
    @Tag("conventions")
    void gameResult_hasNoDisputeColumns() {
        List<String> columns = jdbc.queryForList(
                "SELECT column_name FROM information_schema.columns WHERE table_name = 'game_result'", String.class);

        assertThat(columns).isNotEmpty().doesNotContain("disputed_by_id", "disputed_at", "dispute_note");
    }

    private Long insertGame() {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO game (sport_type, game_status, start_date, time_zone) "
                                + "VALUES ('BASKETBALL', 'SCHEDULED', NOW(), 'UTC') RETURNING id")
                        .getSingleResult())
                .longValue();
    }
}
