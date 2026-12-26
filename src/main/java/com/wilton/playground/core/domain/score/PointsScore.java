package com.wilton.playground.core.domain.score;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;

@Entity
@Table(name = "points_score")
public non-sealed class PointsScore extends SideScore {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "points_score_seq_gen")
    @SequenceGenerator(name = "points_score_seq_gen", sequenceName = "points_score_seq", allocationSize = 50)
    private Long id;

    @Column(name = "points", nullable = false)
    private int points;

    protected PointsScore() {}

    @Override
    public Long getId() {
        return id;
    }

    @Override
    public int total() {
        return points;
    }

    public void setPoints(int points) {
        this.points = points;
    }
}
