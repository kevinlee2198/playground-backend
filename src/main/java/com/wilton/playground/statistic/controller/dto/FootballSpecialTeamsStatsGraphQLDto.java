package com.wilton.playground.statistic.controller.dto;

public class FootballSpecialTeamsStatsGraphQLDto extends AbstractStatisticGraphQLDto {
    private Integer fieldGoalsMade;
    private Integer fieldGoalsAttempted;
    private Integer longestFieldGoal;
    private Integer extraPointsMade;
    private Integer extraPointsAttempted;
    private Integer punts;
    private Integer puntYards;
    private Integer longestPunt;
    private Integer puntReturns;
    private Integer puntReturnYards;
    private Integer puntReturnTouchdowns;
    private Integer kickReturns;
    private Integer kickReturnYards;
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
