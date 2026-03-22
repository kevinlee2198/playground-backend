package com.wilton.playground.core.domain.sport;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;

/**
 * Volleyball set score entity. Belongs to a team volleyball metadata.
 * Volleyball is team-only so there is a single FK.
 */
@Entity
@Table(name = "volleyball_set_score")
public class VolleyballSetScore extends AbstractAuditingEntity<Long> {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "volleyball_set_score_seq_gen")
    @SequenceGenerator(
            name = "volleyball_set_score_seq_gen",
            sequenceName = "volleyball_set_score_seq",
            allocationSize = 50)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "volleyball_team_metadata_id")
    private VolleyballTeamMetadata volleyballTeamMetadata;

    @Column(name = "set_number", nullable = false)
    private int setNumber;

    @Column(name = "points_scored", nullable = false)
    private int pointsScored;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public VolleyballTeamMetadata getVolleyballTeamMetadata() {
        return volleyballTeamMetadata;
    }

    public void setVolleyballTeamMetadata(VolleyballTeamMetadata volleyballTeamMetadata) {
        this.volleyballTeamMetadata = volleyballTeamMetadata;
    }

    public int getSetNumber() {
        return setNumber;
    }

    public void setSetNumber(int setNumber) {
        this.setNumber = setNumber;
    }

    public int getPointsScored() {
        return pointsScored;
    }

    public void setPointsScored(int pointsScored) {
        this.pointsScored = pointsScored;
    }
}
