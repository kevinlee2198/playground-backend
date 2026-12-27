package com.wilton.playground.statistic.domain.soccer;

import static com.wilton.playground.statistic.domain.StatField.count;

import com.wilton.playground.statistic.domain.AbstractStatistic;
import com.wilton.playground.statistic.domain.StatRule;
import com.wilton.playground.statistic.domain.StatSheet;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.util.List;

@Entity
@Table(name = "soccer_stats", uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "game_id"}))
@SequenceGenerator(name = "statistic_seq_gen", sequenceName = "soccer_stats_seq", allocationSize = 50)
public class SoccerStats extends AbstractStatistic {

    public static final StatSheet<SoccerStats> SHEET = new StatSheet<>(
            SoccerStats::new,
            List.of(
                    count("goals", SoccerStats::getGoals, SoccerStats::setGoals),
                    count("assists", SoccerStats::getAssists, SoccerStats::setAssists),
                    count("shots", SoccerStats::getShots, SoccerStats::setShots),
                    count("shotsOnTarget", SoccerStats::getShotsOnTarget, SoccerStats::setShotsOnTarget),
                    count("saves", SoccerStats::getSaves, SoccerStats::setSaves),
                    count("yellowCards", SoccerStats::getYellowCards, SoccerStats::setYellowCards),
                    count("redCards", SoccerStats::getRedCards, SoccerStats::setRedCards)),
            List.of(StatRule.madeOfAttempted("shotsOnTarget", "shots")));

    @Column(name = "goals")
    private Integer goals;

    @Column(name = "assists")
    private Integer assists;

    @Column(name = "shots")
    private Integer shots;

    @Column(name = "shots_on_target")
    private Integer shotsOnTarget;

    @Column(name = "saves")
    private Integer saves;

    @Column(name = "yellow_cards")
    private Integer yellowCards;

    @Column(name = "red_cards")
    private Integer redCards;

    public Integer getGoals() {
        return goals;
    }

    public void setGoals(Integer goals) {
        this.goals = goals;
    }

    public Integer getAssists() {
        return assists;
    }

    public void setAssists(Integer assists) {
        this.assists = assists;
    }

    public Integer getShots() {
        return shots;
    }

    public void setShots(Integer shots) {
        this.shots = shots;
    }

    public Integer getShotsOnTarget() {
        return shotsOnTarget;
    }

    public void setShotsOnTarget(Integer shotsOnTarget) {
        this.shotsOnTarget = shotsOnTarget;
    }

    public Integer getSaves() {
        return saves;
    }

    public void setSaves(Integer saves) {
        this.saves = saves;
    }

    public Integer getYellowCards() {
        return yellowCards;
    }

    public void setYellowCards(Integer yellowCards) {
        this.yellowCards = yellowCards;
    }

    public Integer getRedCards() {
        return redCards;
    }

    public void setRedCards(Integer redCards) {
        this.redCards = redCards;
    }
}
