package com.wilton.playground.statistic.domain.football;

import static com.wilton.playground.statistic.domain.StatField.count;
import static com.wilton.playground.statistic.domain.StatField.signedYards;

import com.wilton.playground.common.shared.ViolationCode;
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
@Table(name = "football_offensive_stats", uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "game_id"}))
@SequenceGenerator(name = "statistic_seq_gen", sequenceName = "football_offensive_stats_seq", allocationSize = 50)
public class FootballOffensiveStats extends AbstractStatistic {

    public static final StatSheet<FootballOffensiveStats> SHEET = new StatSheet<>(
            FootballOffensiveStats::new,
            List.of(
                    count(
                            "completions",
                            FootballOffensiveStats::getCompletions,
                            FootballOffensiveStats::setCompletions),
                    count(
                            "passAttempts",
                            FootballOffensiveStats::getPassAttempts,
                            FootballOffensiveStats::setPassAttempts),
                    signedYards(
                            "passingYards",
                            FootballOffensiveStats::getPassingYards,
                            FootballOffensiveStats::setPassingYards),
                    count(
                            "passingTouchdowns",
                            FootballOffensiveStats::getPassingTouchdowns,
                            FootballOffensiveStats::setPassingTouchdowns),
                    count(
                            "interceptionsThrown",
                            FootballOffensiveStats::getInterceptionsThrown,
                            FootballOffensiveStats::setInterceptionsThrown),
                    count("sacksTaken", FootballOffensiveStats::getSacksTaken, FootballOffensiveStats::setSacksTaken),
                    count(
                            "sackYardsLost",
                            FootballOffensiveStats::getSackYardsLost,
                            FootballOffensiveStats::setSackYardsLost),
                    count(
                            "rushAttempts",
                            FootballOffensiveStats::getRushAttempts,
                            FootballOffensiveStats::setRushAttempts),
                    signedYards(
                            "rushingYards",
                            FootballOffensiveStats::getRushingYards,
                            FootballOffensiveStats::setRushingYards),
                    count(
                            "rushingTouchdowns",
                            FootballOffensiveStats::getRushingTouchdowns,
                            FootballOffensiveStats::setRushingTouchdowns),
                    count("fumbles", FootballOffensiveStats::getFumbles, FootballOffensiveStats::setFumbles),
                    count(
                            "fumblesLost",
                            FootballOffensiveStats::getFumblesLost,
                            FootballOffensiveStats::setFumblesLost),
                    count("receptions", FootballOffensiveStats::getReceptions, FootballOffensiveStats::setReceptions),
                    count("targets", FootballOffensiveStats::getTargets, FootballOffensiveStats::setTargets),
                    signedYards(
                            "receivingYards",
                            FootballOffensiveStats::getReceivingYards,
                            FootballOffensiveStats::setReceivingYards),
                    count(
                            "receivingTouchdowns",
                            FootballOffensiveStats::getReceivingTouchdowns,
                            FootballOffensiveStats::setReceivingTouchdowns)),
            List.of(
                    StatRule.madeOfAttempted("completions", "passAttempts"),
                    new StatRule.NotMore(ViolationCode.FUMBLES_LOST_EXCEED_FUMBLES, List.of("fumblesLost"), "fumbles"),
                    new StatRule.NotMore(ViolationCode.RECEPTIONS_EXCEED_TARGETS, List.of("receptions"), "targets")));

    @Column(name = "completions")
    private Integer completions;

    @Column(name = "pass_attempts")
    private Integer passAttempts;

    @Column(name = "passing_yards")
    private Integer passingYards;

    @Column(name = "passing_touchdowns")
    private Integer passingTouchdowns;

    @Column(name = "interceptions_thrown")
    private Integer interceptionsThrown;

    @Column(name = "sacks_taken")
    private Integer sacksTaken;

    @Column(name = "sack_yards_lost")
    private Integer sackYardsLost;

    @Column(name = "rush_attempts")
    private Integer rushAttempts;

    @Column(name = "rushing_yards")
    private Integer rushingYards;

    @Column(name = "rushing_touchdowns")
    private Integer rushingTouchdowns;

    @Column(name = "fumbles")
    private Integer fumbles;

    @Column(name = "fumbles_lost")
    private Integer fumblesLost;

    @Column(name = "receptions")
    private Integer receptions;

    @Column(name = "targets")
    private Integer targets;

    @Column(name = "receiving_yards")
    private Integer receivingYards;

    @Column(name = "receiving_touchdowns")
    private Integer receivingTouchdowns;

    public Integer getCompletions() {
        return completions;
    }

    public void setCompletions(Integer completions) {
        this.completions = completions;
    }

    public Integer getPassAttempts() {
        return passAttempts;
    }

    public void setPassAttempts(Integer passAttempts) {
        this.passAttempts = passAttempts;
    }

    public Integer getPassingYards() {
        return passingYards;
    }

    public void setPassingYards(Integer passingYards) {
        this.passingYards = passingYards;
    }

    public Integer getPassingTouchdowns() {
        return passingTouchdowns;
    }

    public void setPassingTouchdowns(Integer passingTouchdowns) {
        this.passingTouchdowns = passingTouchdowns;
    }

    public Integer getInterceptionsThrown() {
        return interceptionsThrown;
    }

    public void setInterceptionsThrown(Integer interceptionsThrown) {
        this.interceptionsThrown = interceptionsThrown;
    }

    public Integer getSacksTaken() {
        return sacksTaken;
    }

    public void setSacksTaken(Integer sacksTaken) {
        this.sacksTaken = sacksTaken;
    }

    public Integer getSackYardsLost() {
        return sackYardsLost;
    }

    public void setSackYardsLost(Integer sackYardsLost) {
        this.sackYardsLost = sackYardsLost;
    }

    public Integer getRushAttempts() {
        return rushAttempts;
    }

    public void setRushAttempts(Integer rushAttempts) {
        this.rushAttempts = rushAttempts;
    }

    public Integer getRushingYards() {
        return rushingYards;
    }

    public void setRushingYards(Integer rushingYards) {
        this.rushingYards = rushingYards;
    }

    public Integer getRushingTouchdowns() {
        return rushingTouchdowns;
    }

    public void setRushingTouchdowns(Integer rushingTouchdowns) {
        this.rushingTouchdowns = rushingTouchdowns;
    }

    public Integer getFumbles() {
        return fumbles;
    }

    public void setFumbles(Integer fumbles) {
        this.fumbles = fumbles;
    }

    public Integer getFumblesLost() {
        return fumblesLost;
    }

    public void setFumblesLost(Integer fumblesLost) {
        this.fumblesLost = fumblesLost;
    }

    public Integer getReceptions() {
        return receptions;
    }

    public void setReceptions(Integer receptions) {
        this.receptions = receptions;
    }

    public Integer getTargets() {
        return targets;
    }

    public void setTargets(Integer targets) {
        this.targets = targets;
    }

    public Integer getReceivingYards() {
        return receivingYards;
    }

    public void setReceivingYards(Integer receivingYards) {
        this.receivingYards = receivingYards;
    }

    public Integer getReceivingTouchdowns() {
        return receivingTouchdowns;
    }

    public void setReceivingTouchdowns(Integer receivingTouchdowns) {
        this.receivingTouchdowns = receivingTouchdowns;
    }
}
