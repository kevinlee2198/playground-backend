package com.wilton.playground.statistic.controller.dto;

public class FootballOffensiveStatsGraphQLDto extends AbstractStatisticGraphQLDto {
    private Integer completions;
    private Integer passAttempts;
    private Integer passingYards;
    private Integer passingTouchdowns;
    private Integer interceptionsThrown;
    private Integer sacksTaken;
    private Integer sackYardsLost;
    private Integer rushAttempts;
    private Integer rushingYards;
    private Integer rushingTouchdowns;
    private Integer fumbles;
    private Integer fumblesLost;
    private Integer receptions;
    private Integer targets;
    private Integer receivingYards;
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
