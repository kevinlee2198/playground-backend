package com.wilton.playground.league.competition.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import java.util.HashMap;
import java.util.Map;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Append-only history row for a dispute, void, unfinalize or score edit on a game result. Rows are
 * never updated or deleted by application code; they go away only with their game (FK cascade).
 */
@Entity
@Table(name = "game_result_audit")
public class GameResultAudit extends AbstractAuditingEntity<Long> {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "game_result_audit_seq_gen")
    @SequenceGenerator(name = "game_result_audit_seq_gen", sequenceName = "game_result_audit_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @NotNull
    @Column(name = "game_id")
    private Long gameId;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "action")
    private GameResultAuditAction action;

    @NotNull
    @Column(name = "actor_id")
    private Long actorId;

    @Column(name = "reason")
    private String reason;

    /** Set null by the database when the team instance is deleted; the snapshot keeps the id. */
    @Column(name = "winner_team_instance_id")
    private Long winnerTeamInstanceId;

    @NotNull
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "snapshot", columnDefinition = "jsonb")
    private Map<String, Object> snapshot;

    protected GameResultAudit() {}

    public static GameResultAudit of(
            Long gameId,
            GameResultAuditAction action,
            Long actorId,
            String reason,
            Long winnerTeamInstanceId,
            Map<String, Object> snapshot) {
        GameResultAudit audit = new GameResultAudit();
        audit.gameId = gameId;
        audit.action = action;
        audit.actorId = actorId;
        audit.reason = reason;
        audit.winnerTeamInstanceId = winnerTeamInstanceId;
        audit.snapshot = snapshot;
        return audit;
    }

    /**
     * Captures the result row as it stood before the audited action. Null values are omitted
     * (except the always-present {@code reportedById} / {@code reportedAt}); timestamps are ISO-8601
     * strings.
     */
    public static Map<String, Object> snapshotOf(GameResult row, Long winnerTeamInstanceId) {
        Map<String, Object> snapshot = new HashMap<>();
        snapshot.put("reportedById", row.getReportedById());
        snapshot.put("reportedAt", row.getReportedAt().toString());
        if (row.getConfirmedById() != null) {
            snapshot.put("confirmedById", row.getConfirmedById());
        }
        if (row.getConfirmedAt() != null) {
            snapshot.put("confirmedAt", row.getConfirmedAt().toString());
        }
        if (row.getForfeitWinnerTeamInstanceId() != null) {
            snapshot.put("forfeitWinnerTeamInstanceId", row.getForfeitWinnerTeamInstanceId());
        }
        if (winnerTeamInstanceId != null) {
            snapshot.put("winnerTeamInstanceId", winnerTeamInstanceId);
        }
        return snapshot;
    }

    @Override
    public Long getId() {
        return id;
    }

    public Long getGameId() {
        return gameId;
    }

    public GameResultAuditAction getAction() {
        return action;
    }

    public Long getActorId() {
        return actorId;
    }

    public String getReason() {
        return reason;
    }

    public Long getWinnerTeamInstanceId() {
        return winnerTeamInstanceId;
    }

    public Map<String, Object> getSnapshot() {
        return snapshot;
    }
}
