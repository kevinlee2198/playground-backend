package com.wilton.playground.statistic.service.dto;

import org.springframework.graphql.data.ArgumentValue;

public class BasketballBoxScoreSaveRequest extends AbstractStatisticSaveRequest {
    private final ArgumentValue<Integer> threePointersMade;
    private final ArgumentValue<Integer> threePointersAttempted;
    private final ArgumentValue<Integer> twoPointersMade;
    private final ArgumentValue<Integer> twoPointersAttempted;
    private final ArgumentValue<Integer> freeThrowsMade;
    private final ArgumentValue<Integer> freeThrowsAttempted;
    private final ArgumentValue<Integer> offensiveRebounds;
    private final ArgumentValue<Integer> defensiveRebounds;
    private final ArgumentValue<Integer> assists;
    private final ArgumentValue<Integer> steals;
    private final ArgumentValue<Integer> blocks;
    private final ArgumentValue<Integer> turnovers;
    private final ArgumentValue<Integer> personalFouls;

    private BasketballBoxScoreSaveRequest(Builder builder) {
        super(builder.playerId, builder.gameId);
        this.threePointersMade = builder.threePointersMade;
        this.threePointersAttempted = builder.threePointersAttempted;
        this.twoPointersMade = builder.twoPointersMade;
        this.twoPointersAttempted = builder.twoPointersAttempted;
        this.freeThrowsMade = builder.freeThrowsMade;
        this.freeThrowsAttempted = builder.freeThrowsAttempted;
        this.offensiveRebounds = builder.offensiveRebounds;
        this.defensiveRebounds = builder.defensiveRebounds;
        this.assists = builder.assists;
        this.steals = builder.steals;
        this.blocks = builder.blocks;
        this.turnovers = builder.turnovers;
        this.personalFouls = builder.personalFouls;
    }

    public ArgumentValue<Integer> getThreePointersMade() {
        return threePointersMade;
    }

    public ArgumentValue<Integer> getThreePointersAttempted() {
        return threePointersAttempted;
    }

    public ArgumentValue<Integer> getTwoPointersMade() {
        return twoPointersMade;
    }

    public ArgumentValue<Integer> getTwoPointersAttempted() {
        return twoPointersAttempted;
    }

    public ArgumentValue<Integer> getFreeThrowsMade() {
        return freeThrowsMade;
    }

    public ArgumentValue<Integer> getFreeThrowsAttempted() {
        return freeThrowsAttempted;
    }

    public ArgumentValue<Integer> getOffensiveRebounds() {
        return offensiveRebounds;
    }

    public ArgumentValue<Integer> getDefensiveRebounds() {
        return defensiveRebounds;
    }

    public ArgumentValue<Integer> getAssists() {
        return assists;
    }

    public ArgumentValue<Integer> getSteals() {
        return steals;
    }

    public ArgumentValue<Integer> getBlocks() {
        return blocks;
    }

    public ArgumentValue<Integer> getTurnovers() {
        return turnovers;
    }

    public ArgumentValue<Integer> getPersonalFouls() {
        return personalFouls;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private Long playerId;
        private Long gameId;
        private ArgumentValue<Integer> threePointersMade = ArgumentValue.omitted();
        private ArgumentValue<Integer> threePointersAttempted = ArgumentValue.omitted();
        private ArgumentValue<Integer> twoPointersMade = ArgumentValue.omitted();
        private ArgumentValue<Integer> twoPointersAttempted = ArgumentValue.omitted();
        private ArgumentValue<Integer> freeThrowsMade = ArgumentValue.omitted();
        private ArgumentValue<Integer> freeThrowsAttempted = ArgumentValue.omitted();
        private ArgumentValue<Integer> offensiveRebounds = ArgumentValue.omitted();
        private ArgumentValue<Integer> defensiveRebounds = ArgumentValue.omitted();
        private ArgumentValue<Integer> assists = ArgumentValue.omitted();
        private ArgumentValue<Integer> steals = ArgumentValue.omitted();
        private ArgumentValue<Integer> blocks = ArgumentValue.omitted();
        private ArgumentValue<Integer> turnovers = ArgumentValue.omitted();
        private ArgumentValue<Integer> personalFouls = ArgumentValue.omitted();

        private Builder() {}

        public Builder playerId(Long playerId) {
            this.playerId = playerId;
            return this;
        }

        public Builder gameId(Long gameId) {
            this.gameId = gameId;
            return this;
        }

        public Builder threePointersMade(ArgumentValue<Integer> threePointersMade) {
            this.threePointersMade = threePointersMade;
            return this;
        }

        public Builder threePointersAttempted(ArgumentValue<Integer> threePointersAttempted) {
            this.threePointersAttempted = threePointersAttempted;
            return this;
        }

        public Builder twoPointersMade(ArgumentValue<Integer> twoPointersMade) {
            this.twoPointersMade = twoPointersMade;
            return this;
        }

        public Builder twoPointersAttempted(ArgumentValue<Integer> twoPointersAttempted) {
            this.twoPointersAttempted = twoPointersAttempted;
            return this;
        }

        public Builder freeThrowsMade(ArgumentValue<Integer> freeThrowsMade) {
            this.freeThrowsMade = freeThrowsMade;
            return this;
        }

        public Builder freeThrowsAttempted(ArgumentValue<Integer> freeThrowsAttempted) {
            this.freeThrowsAttempted = freeThrowsAttempted;
            return this;
        }

        public Builder offensiveRebounds(ArgumentValue<Integer> offensiveRebounds) {
            this.offensiveRebounds = offensiveRebounds;
            return this;
        }

        public Builder defensiveRebounds(ArgumentValue<Integer> defensiveRebounds) {
            this.defensiveRebounds = defensiveRebounds;
            return this;
        }

        public Builder assists(ArgumentValue<Integer> assists) {
            this.assists = assists;
            return this;
        }

        public Builder steals(ArgumentValue<Integer> steals) {
            this.steals = steals;
            return this;
        }

        public Builder blocks(ArgumentValue<Integer> blocks) {
            this.blocks = blocks;
            return this;
        }

        public Builder turnovers(ArgumentValue<Integer> turnovers) {
            this.turnovers = turnovers;
            return this;
        }

        public Builder personalFouls(ArgumentValue<Integer> personalFouls) {
            this.personalFouls = personalFouls;
            return this;
        }

        public BasketballBoxScoreSaveRequest build() {
            return new BasketballBoxScoreSaveRequest(this);
        }
    }
}
