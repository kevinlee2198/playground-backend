package com.wilton.playground.statistic.controller.dto;

public class TennisStatsGraphQLDto extends AbstractStatisticGraphQLDto {
    private Integer aces;
    private Integer doubleFaults;
    private Integer firstServesIn;
    private Integer firstServeAttempts;
    private Integer firstServePointsWon;
    private Integer firstServePointsPlayed;
    private Integer secondServePointsWon;
    private Integer secondServePointsPlayed;
    private Integer breakPointsConverted;
    private Integer breakPointOpportunities;
    private Integer breakPointsSaved;
    private Integer breakPointsFaced;
    private Integer returnPointsWon;
    private Integer returnPointsPlayed;
    private Integer winners;
    private Integer unforcedErrors;
    private Integer totalPointsWon;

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

    public Integer getFirstServesIn() {
        return firstServesIn;
    }

    public void setFirstServesIn(Integer firstServesIn) {
        this.firstServesIn = firstServesIn;
    }

    public Integer getFirstServeAttempts() {
        return firstServeAttempts;
    }

    public void setFirstServeAttempts(Integer firstServeAttempts) {
        this.firstServeAttempts = firstServeAttempts;
    }

    public Integer getFirstServePointsWon() {
        return firstServePointsWon;
    }

    public void setFirstServePointsWon(Integer firstServePointsWon) {
        this.firstServePointsWon = firstServePointsWon;
    }

    public Integer getFirstServePointsPlayed() {
        return firstServePointsPlayed;
    }

    public void setFirstServePointsPlayed(Integer firstServePointsPlayed) {
        this.firstServePointsPlayed = firstServePointsPlayed;
    }

    public Integer getSecondServePointsWon() {
        return secondServePointsWon;
    }

    public void setSecondServePointsWon(Integer secondServePointsWon) {
        this.secondServePointsWon = secondServePointsWon;
    }

    public Integer getSecondServePointsPlayed() {
        return secondServePointsPlayed;
    }

    public void setSecondServePointsPlayed(Integer secondServePointsPlayed) {
        this.secondServePointsPlayed = secondServePointsPlayed;
    }

    public Integer getBreakPointsConverted() {
        return breakPointsConverted;
    }

    public void setBreakPointsConverted(Integer breakPointsConverted) {
        this.breakPointsConverted = breakPointsConverted;
    }

    public Integer getBreakPointOpportunities() {
        return breakPointOpportunities;
    }

    public void setBreakPointOpportunities(Integer breakPointOpportunities) {
        this.breakPointOpportunities = breakPointOpportunities;
    }

    public Integer getBreakPointsSaved() {
        return breakPointsSaved;
    }

    public void setBreakPointsSaved(Integer breakPointsSaved) {
        this.breakPointsSaved = breakPointsSaved;
    }

    public Integer getBreakPointsFaced() {
        return breakPointsFaced;
    }

    public void setBreakPointsFaced(Integer breakPointsFaced) {
        this.breakPointsFaced = breakPointsFaced;
    }

    public Integer getReturnPointsWon() {
        return returnPointsWon;
    }

    public void setReturnPointsWon(Integer returnPointsWon) {
        this.returnPointsWon = returnPointsWon;
    }

    public Integer getReturnPointsPlayed() {
        return returnPointsPlayed;
    }

    public void setReturnPointsPlayed(Integer returnPointsPlayed) {
        this.returnPointsPlayed = returnPointsPlayed;
    }

    public Integer getWinners() {
        return winners;
    }

    public void setWinners(Integer winners) {
        this.winners = winners;
    }

    public Integer getUnforcedErrors() {
        return unforcedErrors;
    }

    public void setUnforcedErrors(Integer unforcedErrors) {
        this.unforcedErrors = unforcedErrors;
    }

    public Integer getTotalPointsWon() {
        return totalPointsWon;
    }

    public void setTotalPointsWon(Integer totalPointsWon) {
        this.totalPointsWon = totalPointsWon;
    }
}
