package com.wilton.playground.api.graphql.statistic.dto;

import com.wilton.playground.api.graphql.game.dto.PlayerGraphQLDto;

public class BasketballBoxScoreGraphQLDto {
    private PlayerGraphQLDto player;
    private Long gameId;
    private Integer defensiveRebounds;
    private Integer offensiveRebounds;
    private Integer totalRebounds;
    private Integer assists;
    private Integer steals;
    private Integer blocks;
    private Integer turnovers;
    private Integer personalFouls;
    private Integer points;
    private Integer fieldGoalsMade;
    private Integer fieldGoalsAttempted;
    private Float fieldGoalPercentage;
    private Integer threePointersMade;
    private Integer threePointersAttempted;
    private Float threePointerPercentage;
    private Integer twoPointersMade;
    private Integer twoPointersAttempted;
    private Float twoPointerPercentage;
    private Integer freeThrowsMade;
    private Integer freeThrowsAttempted;
    private Float freeThrowPercentage;

    public PlayerGraphQLDto player() {
        return player;
    }

    public void setPlayer(PlayerGraphQLDto player) {
        this.player = player;
    }

    public Long gameId() {
        return gameId;
    }

    public void setGameId(Long gameId) {
        this.gameId = gameId;
    }

    public Integer defensiveRebounds() {
        return defensiveRebounds;
    }

    public void setDefensiveRebounds(Integer defensiveRebounds) {
        this.defensiveRebounds = defensiveRebounds;
    }

    public Integer offensiveRebounds() {
        return offensiveRebounds;
    }

    public void setOffensiveRebounds(Integer offensiveRebounds) {
        this.offensiveRebounds = offensiveRebounds;
    }

    public Integer totalRebounds() {
        return totalRebounds;
    }

    public void setTotalRebounds(Integer totalRebounds) {
        this.totalRebounds = totalRebounds;
    }

    public Integer assists() {
        return assists;
    }

    public void setAssists(Integer assists) {
        this.assists = assists;
    }

    public Integer steals() {
        return steals;
    }

    public void setSteals(Integer steals) {
        this.steals = steals;
    }

    public Integer blocks() {
        return blocks;
    }

    public void setBlocks(Integer blocks) {
        this.blocks = blocks;
    }

    public Integer turnovers() {
        return turnovers;
    }

    public void setTurnovers(Integer turnovers) {
        this.turnovers = turnovers;
    }

    public Integer personalFouls() {
        return personalFouls;
    }

    public void setPersonalFouls(Integer personalFouls) {
        this.personalFouls = personalFouls;
    }

    public Integer points() {
        return points;
    }

    public void setPoints(Integer points) {
        this.points = points;
    }

    public Integer fieldGoalsMade() {
        return fieldGoalsMade;
    }

    public void setFieldGoalsMade(Integer fieldGoalsMade) {
        this.fieldGoalsMade = fieldGoalsMade;
    }

    public Integer fieldGoalsAttempted() {
        return fieldGoalsAttempted;
    }

    public void setFieldGoalsAttempted(Integer fieldGoalsAttempted) {
        this.fieldGoalsAttempted = fieldGoalsAttempted;
    }

    public Float fieldGoalPercentage() {
        return fieldGoalPercentage;
    }

    public void setFieldGoalPercentage(Float fieldGoalPercentage) {
        this.fieldGoalPercentage = fieldGoalPercentage;
    }

    public Integer threePointersMade() {
        return threePointersMade;
    }

    public void setThreePointersMade(Integer threePointersMade) {
        this.threePointersMade = threePointersMade;
    }

    public Integer threePointersAttempted() {
        return threePointersAttempted;
    }

    public void setThreePointersAttempted(Integer threePointersAttempted) {
        this.threePointersAttempted = threePointersAttempted;
    }

    public Float threePointerPercentage() {
        return threePointerPercentage;
    }

    public void setThreePointerPercentage(Float threePointerPercentage) {
        this.threePointerPercentage = threePointerPercentage;
    }

    public Integer twoPointersMade() {
        return twoPointersMade;
    }

    public void setTwoPointersMade(Integer twoPointersMade) {
        this.twoPointersMade = twoPointersMade;
    }

    public Integer twoPointersAttempted() {
        return twoPointersAttempted;
    }

    public void setTwoPointersAttempted(Integer twoPointersAttempted) {
        this.twoPointersAttempted = twoPointersAttempted;
    }

    public Float twoPointerPercentage() {
        return twoPointerPercentage;
    }

    public void setTwoPointerPercentage(Float twoPointerPercentage) {
        this.twoPointerPercentage = twoPointerPercentage;
    }

    public Integer freeThrowsMade() {
        return freeThrowsMade;
    }

    public void setFreeThrowsMade(Integer freeThrowsMade) {
        this.freeThrowsMade = freeThrowsMade;
    }

    public Integer freeThrowsAttempted() {
        return freeThrowsAttempted;
    }

    public void setFreeThrowsAttempted(Integer freeThrowsAttempted) {
        this.freeThrowsAttempted = freeThrowsAttempted;
    }

    public Float freeThrowPercentage() {
        return freeThrowPercentage;
    }

    public void setFreeThrowPercentage(Float freeThrowPercentage) {
        this.freeThrowPercentage = freeThrowPercentage;
    }
}
