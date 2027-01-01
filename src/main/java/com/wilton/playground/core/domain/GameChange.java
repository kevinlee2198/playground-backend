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
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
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

    public GameChange fromScore(List<GameSide> sides, Map<Long, Integer> totalsBySideId) {
        this.scoreBefore = bySideNumber(sides, totalsBySideId);
        return this;
    }

    public GameChange toScore(List<GameSide> sides, Map<Long, Integer> totalsBySideId) {
        this.scoreAfter = bySideNumber(sides, totalsBySideId);
        return this;
    }

    public GameChange withNote(String text) {
        this.note = text;
        return this;
    }

    public Long getId() {
        return id;
    }

    public GameChangeAction getAction() {
        return action;
    }

    public Long getByUserId() {
        return byUserId;
    }

    public Long getSideId() {
        return sideId;
    }

    public List<Integer> getScoreBefore() {
        return scoreBefore == null ? null : Arrays.asList(scoreBefore);
    }

    public List<Integer> getScoreAfter() {
        return scoreAfter == null ? null : Arrays.asList(scoreAfter);
    }

    public String getNote() {
        return note;
    }

    public Instant getChangedAt() {
        return changedAt;
    }

    private static Integer[] bySideNumber(List<GameSide> sides, Map<Long, Integer> totalsBySideId) {
        if (totalsBySideId.isEmpty()) {
            return null;
        }
        return sides.stream()
                .sorted(Comparator.comparing(GameSide::getSideNumber))
                .map(side -> totalsBySideId.get(side.getId()))
                .toArray(Integer[]::new);
    }
}
