package com.wilton.playground.statistic.service.basketball.dto;

import org.springframework.util.Assert;

import java.util.Optional;

public class BasketballBoxScoreSaveRequest {
    private final Long playerId;
    private final Long gameId;
    private final Integer fieldGoalsMade;
    private final Integer fieldGoalsAttempted;
    private final Float fieldGoalPercentage;
    private final Integer threePointersMade;
    private final Integer threePointersAttempted;
    private final Float threePointerPercentage;
    private final Integer twoPointersMade;
    private final Integer twoPointersAttempted;
    private final Float twoPointerPercentage;
    private final Integer freeThrowsMade;
    private final Integer freeThrowsAttempted;
    private final Float freeThrowPercentage;
    private final Integer offensiveRebounds;
    private final Integer defensiveRebounds;
    private final Integer totalRebounds;
    private final Integer assists;
    private final Integer steals;
    private final Integer blocks;
    private final Integer turnovers;
    private final Integer personalFouls;
    private final Integer points;

    private BasketballBoxScoreSaveRequest(Builder builder) {
        this.playerId = builder.playerId;
        this.gameId = builder.gameId;
        this.fieldGoalsMade = builder.fieldGoalsMade;
        this.fieldGoalsAttempted = builder.fieldGoalsAttempted;
        this.fieldGoalPercentage = builder.fieldGoalPercentage;
        this.threePointersMade = builder.threePointersMade;
        this.threePointersAttempted = builder.threePointersAttempted;
        this.threePointerPercentage = builder.threePointerPercentage;
        this.twoPointersMade = builder.twoPointersMade;
        this.twoPointersAttempted = builder.twoPointersAttempted;
        this.twoPointerPercentage = builder.twoPointerPercentage;
        this.freeThrowsMade = builder.freeThrowsMade;
        this.freeThrowsAttempted = builder.freeThrowsAttempted;
        this.freeThrowPercentage = builder.freeThrowPercentage;
        this.offensiveRebounds = builder.offensiveRebounds;
        this.defensiveRebounds = builder.defensiveRebounds;
        this.totalRebounds = builder.totalRebounds;
        this.assists = builder.assists;
        this.steals = builder.steals;
        this.blocks = builder.blocks;
        this.turnovers = builder.turnovers;
        this.personalFouls = builder.personalFouls;
        this.points = builder.points;
    }

    public Long getPlayerId() {
        return playerId;
    }

    public Long getGameId() {
        return gameId;
    }

    public Integer getFieldGoalsMade() {
        return fieldGoalsMade;
    }

    public Integer getFieldGoalsAttempted() {
        return fieldGoalsAttempted;
    }

    public Float getFieldGoalPercentage() {
        return fieldGoalPercentage;
    }

    public Integer getThreePointersMade() {
        return threePointersMade;
    }

    public Integer getThreePointersAttempted() {
        return threePointersAttempted;
    }

    public Float getThreePointerPercentage() {
        return threePointerPercentage;
    }

    public Integer getTwoPointersMade() {
        return twoPointersMade;
    }

    public Integer getTwoPointersAttempted() {
        return twoPointersAttempted;
    }

    public Float getTwoPointerPercentage() {
        return twoPointerPercentage;
    }

    public Integer getFreeThrowsMade() {
        return freeThrowsMade;
    }

    public Integer getFreeThrowsAttempted() {
        return freeThrowsAttempted;
    }

    public Float getFreeThrowPercentage() {
        return freeThrowPercentage;
    }

    public Integer getOffensiveRebounds() {
        return offensiveRebounds;
    }

    public Integer getDefensiveRebounds() {
        return defensiveRebounds;
    }

    public Integer getTotalRebounds() {
        return totalRebounds;
    }

    public Integer getAssists() {
        return assists;
    }

    public Integer getSteals() {
        return steals;
    }

    public Integer getBlocks() {
        return blocks;
    }

    public Integer getTurnovers() {
        return turnovers;
    }

    public Integer getPersonalFouls() {
        return personalFouls;
    }

    public Integer getPoints() {
        return points;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private Long playerId;
        private Long gameId;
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
        private Integer offensiveRebounds;
        private Integer defensiveRebounds;
        private Integer totalRebounds;
        private Integer assists;
        private Integer steals;
        private Integer blocks;
        private Integer turnovers;
        private Integer personalFouls;
        private Integer points;

        private Builder() {
        }

        public Builder playerId(Long playerId) {
            this.playerId = playerId;
            return this;
        }

        public Builder gameId(Long gameId) {
            this.gameId = gameId;
            return this;
        }

        public Builder threePointersMade(Integer threePointersMade) {
            this.threePointersMade = threePointersMade;
            return this;
        }

        public Builder threePointersAttempted(Integer threePointersAttempted) {
            this.threePointersAttempted = threePointersAttempted;
            return this;
        }

        public Builder twoPointersMade(Integer twoPointersMade) {
            this.twoPointersMade = twoPointersMade;
            return this;
        }

        public Builder twoPointersAttempted(Integer twoPointersAttempted) {
            this.twoPointersAttempted = twoPointersAttempted;
            return this;
        }

        public Builder freeThrowsMade(Integer freeThrowsMade) {
            this.freeThrowsMade = freeThrowsMade;
            return this;
        }

        public Builder freeThrowsAttempted(Integer freeThrowsAttempted) {
            this.freeThrowsAttempted = freeThrowsAttempted;
            return this;
        }

        public Builder offensiveRebounds(Integer offensiveRebounds) {
            this.offensiveRebounds = offensiveRebounds;
            return this;
        }

        public Builder defensiveRebounds(Integer defensiveRebounds) {
            this.defensiveRebounds = defensiveRebounds;
            return this;
        }

        public Builder assists(Integer assists) {
            this.assists = assists;
            return this;
        }

        public Builder steals(Integer steals) {
            this.steals = steals;
            return this;
        }

        public Builder blocks(Integer blocks) {
            this.blocks = blocks;
            return this;
        }

        public Builder turnovers(Integer turnovers) {
            this.turnovers = turnovers;
            return this;
        }

        public Builder personalFouls(Integer personalFouls) {
            this.personalFouls = personalFouls;
            return this;
        }

        public BasketballBoxScoreSaveRequest build() {
            Assert.notNull(playerId, "playerId cannot be null");
            Assert.notNull(gameId, "gameId cannot be null");

            this.fieldGoalsMade = calculateFieldGoalValue(twoPointersMade, threePointersMade);
            this.fieldGoalsAttempted = calculateFieldGoalValue(twoPointersAttempted, threePointersAttempted);
            this.fieldGoalPercentage = calculatePercentage(fieldGoalsMade, fieldGoalsAttempted);
            this.threePointerPercentage = calculatePercentage(threePointersMade, threePointersAttempted);
            this.twoPointerPercentage = calculatePercentage(twoPointersMade, twoPointersAttempted);
            this.freeThrowPercentage = calculatePercentage(freeThrowsMade, freeThrowsAttempted);
            this.totalRebounds = calculateTotalRebounds();
            this.points = calculatePoints();
            return new BasketballBoxScoreSaveRequest(this);
        }

        private Integer calculateFieldGoalValue(Integer twoPointers, Integer threePointers) {
            if (twoPointers == null && threePointers == null) {
                return null;
            }
            int twoPointersNotNull = Optional.ofNullable(twoPointers).orElse(0);
            int threePointersNotNull = Optional.ofNullable(threePointers).orElse(0);
            return twoPointersNotNull + threePointersNotNull;
        }

        private Float calculatePercentage(Integer made, Integer attempted) {
            Float percentage = null;
            if (made != null && attempted != null && attempted > 0) {
                percentage = (float) made / attempted;
            }
            return percentage;
        }

        private Integer calculateTotalRebounds() {
            Integer totalRebounds;
            if (offensiveRebounds == null && defensiveRebounds == null) {
                totalRebounds = null;
            } else if (offensiveRebounds == null) {
                totalRebounds = defensiveRebounds;
            } else if (defensiveRebounds == null) {
                totalRebounds = offensiveRebounds;
            } else {
                totalRebounds = offensiveRebounds + defensiveRebounds;
            }
            return totalRebounds;
        }

        private Integer calculatePoints() {
            if (freeThrowsMade == null && twoPointersMade == null && threePointersMade == null) {
                return null;
            }

            int freeThrowsValue = freeThrowsMade != null ? freeThrowsMade : 0;
            int twoPointerValue = twoPointersMade != null ? 2 * twoPointersMade : 0;
            int threePointerValue = threePointersMade != null ? 3 * threePointersMade : 0;
            return freeThrowsValue + twoPointerValue + threePointerValue;
        }
    }
}
