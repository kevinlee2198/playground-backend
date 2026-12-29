package com.wilton.playground.core.domain.score;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import com.wilton.playground.common.shared.ScoreKind;
import com.wilton.playground.core.domain.GameSide;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.OneToOne;
import jakarta.validation.constraints.NotNull;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

@MappedSuperclass
public abstract sealed class SideScore extends AbstractAuditingEntity<Long>
        permits PointsScore, SetsScore, TennisScore {

    @NotNull
    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "side_id", updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private GameSide side;

    protected SideScore() {}

    public static SideScore of(ScoreKind kind, GameSide side) {
        SideScore score =
                switch (kind) {
                    case POINTS -> new PointsScore();
                    case SETS -> new SetsScore();
                    case TENNIS -> new TennisScore();
                };
        score.side = side;
        return score;
    }

    public abstract int total();

    public Long sideId() {
        return side.getId();
    }
}
