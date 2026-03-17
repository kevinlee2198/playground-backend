package com.wilton.playground.statistic.controller.dto;

public class PickleballStatisticsGraphQLDto extends AbstractStatisticGraphQLDto {
    private Integer aces;
    private Integer faults;
    private Integer doubleFaults;
    private Integer pointsWon;
    private Integer winners;
    private Integer unforcedErrors;
    private Integer forcedErrors;
    private Integer dinks;
    private Integer drives;
    private Integer drops;
    private Integer lobs;
    private Integer volleys;
    private Integer overheads;

    public Integer getAces() {
        return aces;
    }

    public void setAces(Integer aces) {
        this.aces = aces;
    }

    public Integer getFaults() {
        return faults;
    }

    public void setFaults(Integer faults) {
        this.faults = faults;
    }

    public Integer getDoubleFaults() {
        return doubleFaults;
    }

    public void setDoubleFaults(Integer doubleFaults) {
        this.doubleFaults = doubleFaults;
    }

    public Integer getPointsWon() {
        return pointsWon;
    }

    public void setPointsWon(Integer pointsWon) {
        this.pointsWon = pointsWon;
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

    public Integer getForcedErrors() {
        return forcedErrors;
    }

    public void setForcedErrors(Integer forcedErrors) {
        this.forcedErrors = forcedErrors;
    }

    public Integer getDinks() {
        return dinks;
    }

    public void setDinks(Integer dinks) {
        this.dinks = dinks;
    }

    public Integer getDrives() {
        return drives;
    }

    public void setDrives(Integer drives) {
        this.drives = drives;
    }

    public Integer getDrops() {
        return drops;
    }

    public void setDrops(Integer drops) {
        this.drops = drops;
    }

    public Integer getLobs() {
        return lobs;
    }

    public void setLobs(Integer lobs) {
        this.lobs = lobs;
    }

    public Integer getVolleys() {
        return volleys;
    }

    public void setVolleys(Integer volleys) {
        this.volleys = volleys;
    }

    public Integer getOverheads() {
        return overheads;
    }

    public void setOverheads(Integer overheads) {
        this.overheads = overheads;
    }
}
