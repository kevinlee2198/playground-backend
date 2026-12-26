package com.wilton.playground.core.domain.score;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import com.wilton.playground.common.shared.ScoreKind;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.TeamInstance;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.OneToOne;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

@MappedSuperclass
public abstract sealed class SideScore extends AbstractAuditingEntity<Long>
        permits PointsScore, SetsScore, TennisScore {

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "team_instance_id", updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private TeamInstance teamInstance;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "individual_participant_id", updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private IndividualParticipant individualParticipant;

    protected SideScore() {}

    public static SideScore of(ScoreKind kind, TeamInstance team) {
        SideScore score = ofKind(kind);
        score.teamInstance = team;
        return score;
    }

    public static SideScore of(ScoreKind kind, IndividualParticipant player) {
        SideScore score = ofKind(kind);
        score.individualParticipant = player;
        return score;
    }

    public abstract int total();

    public Long sideId() {
        return teamInstance != null ? teamInstance.getId() : individualParticipant.getId();
    }

    private static SideScore ofKind(ScoreKind kind) {
        return switch (kind) {
            case POINTS -> new PointsScore();
            case SETS -> new SetsScore();
            case TENNIS -> new TennisScore();
        };
    }
}
