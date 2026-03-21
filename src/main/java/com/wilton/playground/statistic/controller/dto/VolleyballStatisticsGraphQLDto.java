package com.wilton.playground.statistic.controller.dto;

public class VolleyballStatisticsGraphQLDto extends AbstractStatisticGraphQLDto {
    private Integer kills;
    private Integer attackErrors;
    private Integer attackAttempts;
    private Integer aces;
    private Integer serviceErrors;
    private Integer blocks;
    private Integer blockErrors;
    private Integer digs;
    private Integer receptionErrors;
    private Integer assists;
    private Integer points;

    public Integer getKills() {
        return kills;
    }

    public void setKills(Integer kills) {
        this.kills = kills;
    }

    public Integer getAttackErrors() {
        return attackErrors;
    }

    public void setAttackErrors(Integer attackErrors) {
        this.attackErrors = attackErrors;
    }

    public Integer getAttackAttempts() {
        return attackAttempts;
    }

    public void setAttackAttempts(Integer attackAttempts) {
        this.attackAttempts = attackAttempts;
    }

    public Integer getAces() {
        return aces;
    }

    public void setAces(Integer aces) {
        this.aces = aces;
    }

    public Integer getServiceErrors() {
        return serviceErrors;
    }

    public void setServiceErrors(Integer serviceErrors) {
        this.serviceErrors = serviceErrors;
    }

    public Integer getBlocks() {
        return blocks;
    }

    public void setBlocks(Integer blocks) {
        this.blocks = blocks;
    }

    public Integer getBlockErrors() {
        return blockErrors;
    }

    public void setBlockErrors(Integer blockErrors) {
        this.blockErrors = blockErrors;
    }

    public Integer getDigs() {
        return digs;
    }

    public void setDigs(Integer digs) {
        this.digs = digs;
    }

    public Integer getReceptionErrors() {
        return receptionErrors;
    }

    public void setReceptionErrors(Integer receptionErrors) {
        this.receptionErrors = receptionErrors;
    }

    public Integer getAssists() {
        return assists;
    }

    public void setAssists(Integer assists) {
        this.assists = assists;
    }

    public Integer getPoints() {
        return points;
    }

    public void setPoints(Integer points) {
        this.points = points;
    }
}
