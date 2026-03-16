package com.wilton.playground.statistic.domain.football;

import com.wilton.playground.statistic.domain.AbstractStatistic;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

@Entity
@Table(
        name = "football_special_teams_stats",
        uniqueConstraints = @UniqueConstraint(columnNames = {"player_id", "game_id"}))
@SequenceGenerator(name = "statistic_seq_gen", sequenceName = "football_special_teams_stats_seq", allocationSize = 50)
public class FootballSpecialTeamsStats extends AbstractStatistic {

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
