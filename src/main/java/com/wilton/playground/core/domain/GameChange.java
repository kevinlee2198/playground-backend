package com.wilton.playground.core.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.List;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "game_change")
public class GameChange {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "game_change_seq_gen")
    @SequenceGenerator(name = "game_change_seq_gen", sequenceName = "game_change_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @Column(name = "game_id")
    private Long gameId;

    @Enumerated(EnumType.STRING)
    @Column(name = "action")
    private GameChangeAction action;

    @Column(name = "by_user_id")
    private Long byUserId;

    @Column(name = "side_id")
    private Long sideId;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "score_before", columnDefinition = "INTEGER[]")
    private Integer[] scoreBefore;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "score_after", columnDefinition = "INTEGER[]")
    private Integer[] scoreAfter;

    @Column(name = "note")
    private String note;

    @Column(name = "changed_at")
    private Instant changedAt;

    protected GameChange() {}

    public GameChange(Long gameId, GameChangeAction action, Long byUserId, Instant changedAt) {
        this.gameId = gameId;
        this.action = action;
        this.byUserId = byUserId;
        this.changedAt = changedAt;
    }

    public GameChange stating(Long winnerSideId) {
        this.sideId = winnerSideId;
        return this;
    }

    public GameChange fromScore(List<Integer> totalsBySideNumber) {
        this.scoreBefore = orNullWhenNone(totalsBySideNumber);
        return this;
    }

    public GameChange toScore(List<Integer> totalsBySideNumber) {
        this.scoreAfter = orNullWhenNone(totalsBySideNumber);
        return this;
    }

    public GameChange withNote(String text) {
        this.note = text;
        return this;
    }

    private static Integer[] orNullWhenNone(List<Integer> totals) {
        return totals.stream().allMatch(total -> total == null) ? null : totals.toArray(Integer[]::new);
    }
}
