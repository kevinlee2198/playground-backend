package com.wilton.playground.statistic.controller.dto;

public class FootballDefensiveStatsGraphQLDto extends AbstractStatisticGraphQLDto {
    private Integer soloTackles;
    private Integer assistedTackles;
    private Integer sacks;
    private Integer tacklesForLoss;
    private Integer passesDefended;
    private Integer interceptions;
    private Integer interceptionReturnYards;
    private Integer interceptionReturnTouchdowns;
    private Integer forcedFumbles;
    private Integer fumbleRecoveries;
    private Integer fumbleReturnYards;
    private Integer fumbleReturnTouchdowns;
    private Integer safeties;

    public Integer getSoloTackles() {
        return soloTackles;
    }

    public void setSoloTackles(Integer soloTackles) {
        this.soloTackles = soloTackles;
    }

    public Integer getAssistedTackles() {
        return assistedTackles;
    }

    public void setAssistedTackles(Integer assistedTackles) {
        this.assistedTackles = assistedTackles;
    }

    public Integer getSacks() {
        return sacks;
    }

    public void setSacks(Integer sacks) {
        this.sacks = sacks;
    }

    public Integer getTacklesForLoss() {
        return tacklesForLoss;
    }

    public void setTacklesForLoss(Integer tacklesForLoss) {
        this.tacklesForLoss = tacklesForLoss;
    }

    public Integer getPassesDefended() {
        return passesDefended;
    }

    public void setPassesDefended(Integer passesDefended) {
        this.passesDefended = passesDefended;
    }

    public Integer getInterceptions() {
        return interceptions;
    }

    public void setInterceptions(Integer interceptions) {
        this.interceptions = interceptions;
    }

    public Integer getInterceptionReturnYards() {
        return interceptionReturnYards;
    }

    public void setInterceptionReturnYards(Integer interceptionReturnYards) {
        this.interceptionReturnYards = interceptionReturnYards;
    }

    public Integer getInterceptionReturnTouchdowns() {
        return interceptionReturnTouchdowns;
    }

    public void setInterceptionReturnTouchdowns(Integer interceptionReturnTouchdowns) {
        this.interceptionReturnTouchdowns = interceptionReturnTouchdowns;
    }

    public Integer getForcedFumbles() {
        return forcedFumbles;
    }

    public void setForcedFumbles(Integer forcedFumbles) {
        this.forcedFumbles = forcedFumbles;
    }

    public Integer getFumbleRecoveries() {
        return fumbleRecoveries;
    }

    public void setFumbleRecoveries(Integer fumbleRecoveries) {
        this.fumbleRecoveries = fumbleRecoveries;
    }

    public Integer getFumbleReturnYards() {
        return fumbleReturnYards;
    }

    public void setFumbleReturnYards(Integer fumbleReturnYards) {
        this.fumbleReturnYards = fumbleReturnYards;
    }

    public Integer getFumbleReturnTouchdowns() {
        return fumbleReturnTouchdowns;
    }

    public void setFumbleReturnTouchdowns(Integer fumbleReturnTouchdowns) {
        this.fumbleReturnTouchdowns = fumbleReturnTouchdowns;
    }

    public Integer getSafeties() {
        return safeties;
    }

    public void setSafeties(Integer safeties) {
        this.safeties = safeties;
    }
}
