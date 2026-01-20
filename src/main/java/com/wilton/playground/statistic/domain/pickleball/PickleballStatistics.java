package com.wilton.playground.statistic.domain.pickleball;

import com.wilton.playground.statistic.domain.AbstractStatistic;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

@Entity
@Table(name = "pickleball_statistics", uniqueConstraints = @UniqueConstraint(columnNames = {"player_id", "game_id"}))
@SequenceGenerator(name = "statistic_seq_gen", sequenceName = "pickleball_statistics_seq", allocationSize = 50)
public class PickleballStatistics extends AbstractStatistic {
    @Column(name = "points_won")
    private Integer pointsWon;

    @Column(name = "faults")
    private Integer faults;

    @Column(name = "aces")
    private Integer aces;

    @Column(name = "double_faults")
    private Integer doubleFaults;

    public Integer getPointsWon() {
        return pointsWon;
    }

    public void setPointsWon(Integer pointsWon) {
        this.pointsWon = pointsWon;
    }

    public Integer getFaults() {
        return faults;
    }

    public void setFaults(Integer faults) {
        this.faults = faults;
    }

    public Integer getAces() {
        return aces;
    }

    public void setAces(Integer aces) {
        this.aces = aces;
    }

    public Integer getDoubleFaults() {
        return doubleFaults;
    }

    public void setDoubleFaults(Integer doubleFaults) {
        this.doubleFaults = doubleFaults;
    }
}
