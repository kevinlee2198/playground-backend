package com.wilton.playground.statistic.domain.football;

import static com.wilton.playground.statistic.domain.StatField.count;
import static com.wilton.playground.statistic.domain.StatField.signedYards;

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
@Table(
        name = "football_special_teams_stats",
        uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "game_id"}))
@SequenceGenerator(name = "statistic_seq_gen", sequenceName = "football_special_teams_stats_seq", allocationSize = 50)
public class FootballSpecialTeamsStats extends AbstractStatistic {

    public static final StatSheet<FootballSpecialTeamsStats> SHEET = new StatSheet<>(
            FootballSpecialTeamsStats::new,
            List.of(
                    count(
                            "fieldGoalsMade",
                            FootballSpecialTeamsStats::getFieldGoalsMade,
                            FootballSpecialTeamsStats::setFieldGoalsMade),
                    count(
                            "fieldGoalsAttempted",
                            FootballSpecialTeamsStats::getFieldGoalsAttempted,
                            FootballSpecialTeamsStats::setFieldGoalsAttempted),
                    count(
                            "longestFieldGoal",
                            FootballSpecialTeamsStats::getLongestFieldGoal,
                            FootballSpecialTeamsStats::setLongestFieldGoal),
                    count(
                            "extraPointsMade",
                            FootballSpecialTeamsStats::getExtraPointsMade,
                            FootballSpecialTeamsStats::setExtraPointsMade),
                    count(
                            "extraPointsAttempted",
                            FootballSpecialTeamsStats::getExtraPointsAttempted,
                            FootballSpecialTeamsStats::setExtraPointsAttempted),
                    count("punts", FootballSpecialTeamsStats::getPunts, FootballSpecialTeamsStats::setPunts),
                    count(
                            "puntYards",
                            FootballSpecialTeamsStats::getPuntYards,
                            FootballSpecialTeamsStats::setPuntYards),
                    count(
                            "longestPunt",
                            FootballSpecialTeamsStats::getLongestPunt,
                            FootballSpecialTeamsStats::setLongestPunt),
                    count(
                            "puntReturns",
                            FootballSpecialTeamsStats::getPuntReturns,
                            FootballSpecialTeamsStats::setPuntReturns),
                    signedYards(
                            "puntReturnYards",
                            FootballSpecialTeamsStats::getPuntReturnYards,
                            FootballSpecialTeamsStats::setPuntReturnYards),
                    count(
                            "puntReturnTouchdowns",
                            FootballSpecialTeamsStats::getPuntReturnTouchdowns,
                            FootballSpecialTeamsStats::setPuntReturnTouchdowns),
                    count(
                            "kickReturns",
                            FootballSpecialTeamsStats::getKickReturns,
                            FootballSpecialTeamsStats::setKickReturns),
                    signedYards(
                            "kickReturnYards",
                            FootballSpecialTeamsStats::getKickReturnYards,
                            FootballSpecialTeamsStats::setKickReturnYards),
                    count(
                            "kickReturnTouchdowns",
                            FootballSpecialTeamsStats::getKickReturnTouchdowns,
                            FootballSpecialTeamsStats::setKickReturnTouchdowns)),
            List.of(
                    StatRule.madeOfAttempted("fieldGoalsMade", "fieldGoalsAttempted"),
                    StatRule.madeOfAttempted("extraPointsMade", "extraPointsAttempted")));

    @Column(name = "field_goals_made")
    private Integer fieldGoalsMade;

    @Column(name = "field_goals_attempted")
    private Integer fieldGoalsAttempted;

    @Column(name = "longest_field_goal")
    private Integer longestFieldGoal;

    @Column(name = "extra_points_made")
    private Integer extraPointsMade;

    @Column(name = "extra_points_attempted")
    private Integer extraPointsAttempted;

    @Column(name = "punts")
    private Integer punts;

    @Column(name = "punt_yards")
    private Integer puntYards;

    @Column(name = "longest_punt")
    private Integer longestPunt;

    @Column(name = "punt_returns")
    private Integer puntReturns;

    @Column(name = "punt_return_yards")
    private Integer puntReturnYards;

    @Column(name = "punt_return_touchdowns")
    private Integer puntReturnTouchdowns;

    @Column(name = "kick_returns")
    private Integer kickReturns;

    @Column(name = "kick_return_yards")
    private Integer kickReturnYards;

    @Column(name = "kick_return_touchdowns")
    private Integer kickReturnTouchdowns;

    public Integer getFieldGoalsMade() {
        return fieldGoalsMade;
    }

    public void setFieldGoalsMade(Integer fieldGoalsMade) {
        this.fieldGoalsMade = fieldGoalsMade;
    }

    public Integer getFieldGoalsAttempted() {
        return fieldGoalsAttempted;
    }

    public void setFieldGoalsAttempted(Integer fieldGoalsAttempted) {
        this.fieldGoalsAttempted = fieldGoalsAttempted;
    }

    public Integer getLongestFieldGoal() {
        return longestFieldGoal;
    }

    public void setLongestFieldGoal(Integer longestFieldGoal) {
        this.longestFieldGoal = longestFieldGoal;
    }

    public Integer getExtraPointsMade() {
        return extraPointsMade;
    }

    public void setExtraPointsMade(Integer extraPointsMade) {
        this.extraPointsMade = extraPointsMade;
    }

    public Integer getExtraPointsAttempted() {
        return extraPointsAttempted;
    }

    public void setExtraPointsAttempted(Integer extraPointsAttempted) {
        this.extraPointsAttempted = extraPointsAttempted;
    }

    public Integer getPunts() {
        return punts;
    }

    public void setPunts(Integer punts) {
        this.punts = punts;
    }

    public Integer getPuntYards() {
        return puntYards;
    }

    public void setPuntYards(Integer puntYards) {
        this.puntYards = puntYards;
    }

    public Integer getLongestPunt() {
        return longestPunt;
    }

    public void setLongestPunt(Integer longestPunt) {
        this.longestPunt = longestPunt;
    }

    public Integer getPuntReturns() {
        return puntReturns;
    }

    public void setPuntReturns(Integer puntReturns) {
        this.puntReturns = puntReturns;
    }

    public Integer getPuntReturnYards() {
        return puntReturnYards;
    }

    public void setPuntReturnYards(Integer puntReturnYards) {
        this.puntReturnYards = puntReturnYards;
    }

    public Integer getPuntReturnTouchdowns() {
        return puntReturnTouchdowns;
    }

    public void setPuntReturnTouchdowns(Integer puntReturnTouchdowns) {
        this.puntReturnTouchdowns = puntReturnTouchdowns;
    }

    public Integer getKickReturns() {
        return kickReturns;
    }

    public void setKickReturns(Integer kickReturns) {
        this.kickReturns = kickReturns;
    }

    public Integer getKickReturnYards() {
        return kickReturnYards;
    }

    public void setKickReturnYards(Integer kickReturnYards) {
        this.kickReturnYards = kickReturnYards;
    }

    public Integer getKickReturnTouchdowns() {
        return kickReturnTouchdowns;
    }

    public void setKickReturnTouchdowns(Integer kickReturnTouchdowns) {
        this.kickReturnTouchdowns = kickReturnTouchdowns;
    }
}
