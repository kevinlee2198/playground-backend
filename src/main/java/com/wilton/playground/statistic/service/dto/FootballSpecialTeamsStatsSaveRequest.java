package com.wilton.playground.statistic.service.dto;

import org.springframework.graphql.data.ArgumentValue;

public class FootballSpecialTeamsStatsSaveRequest extends AbstractStatisticSaveRequest {
    private final ArgumentValue<Integer> fieldGoalsMade;
    private final ArgumentValue<Integer> fieldGoalsAttempted;
    private final ArgumentValue<Integer> longestFieldGoal;
    private final ArgumentValue<Integer> extraPointsMade;
    private final ArgumentValue<Integer> extraPointsAttempted;
    private final ArgumentValue<Integer> punts;
    private final ArgumentValue<Integer> puntYards;
    private final ArgumentValue<Integer> longestPunt;
    private final ArgumentValue<Integer> puntReturns;
    private final ArgumentValue<Integer> puntReturnYards;
    private final ArgumentValue<Integer> puntReturnTouchdowns;
    private final ArgumentValue<Integer> kickReturns;
    private final ArgumentValue<Integer> kickReturnYards;
    private final ArgumentValue<Integer> kickReturnTouchdowns;

    private FootballSpecialTeamsStatsSaveRequest(Builder builder) {
        super(builder.playerId, builder.gameId);
        this.fieldGoalsMade = builder.fieldGoalsMade;
        this.fieldGoalsAttempted = builder.fieldGoalsAttempted;
        this.longestFieldGoal = builder.longestFieldGoal;
        this.extraPointsMade = builder.extraPointsMade;
        this.extraPointsAttempted = builder.extraPointsAttempted;
        this.punts = builder.punts;
        this.puntYards = builder.puntYards;
        this.longestPunt = builder.longestPunt;
        this.puntReturns = builder.puntReturns;
        this.puntReturnYards = builder.puntReturnYards;
        this.puntReturnTouchdowns = builder.puntReturnTouchdowns;
        this.kickReturns = builder.kickReturns;
        this.kickReturnYards = builder.kickReturnYards;
        this.kickReturnTouchdowns = builder.kickReturnTouchdowns;
    }

    public ArgumentValue<Integer> getFieldGoalsMade() {
        return fieldGoalsMade;
    }

    public ArgumentValue<Integer> getFieldGoalsAttempted() {
        return fieldGoalsAttempted;
    }

    public ArgumentValue<Integer> getLongestFieldGoal() {
        return longestFieldGoal;
    }

    public ArgumentValue<Integer> getExtraPointsMade() {
        return extraPointsMade;
    }

    public ArgumentValue<Integer> getExtraPointsAttempted() {
        return extraPointsAttempted;
    }

    public ArgumentValue<Integer> getPunts() {
        return punts;
    }

    public ArgumentValue<Integer> getPuntYards() {
        return puntYards;
    }

    public ArgumentValue<Integer> getLongestPunt() {
        return longestPunt;
    }

    public ArgumentValue<Integer> getPuntReturns() {
        return puntReturns;
    }

    public ArgumentValue<Integer> getPuntReturnYards() {
        return puntReturnYards;
    }

    public ArgumentValue<Integer> getPuntReturnTouchdowns() {
        return puntReturnTouchdowns;
    }

    public ArgumentValue<Integer> getKickReturns() {
        return kickReturns;
    }

    public ArgumentValue<Integer> getKickReturnYards() {
        return kickReturnYards;
    }

    public ArgumentValue<Integer> getKickReturnTouchdowns() {
        return kickReturnTouchdowns;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private Long playerId;
        private Long gameId;
        private ArgumentValue<Integer> fieldGoalsMade = ArgumentValue.omitted();
        private ArgumentValue<Integer> fieldGoalsAttempted = ArgumentValue.omitted();
        private ArgumentValue<Integer> longestFieldGoal = ArgumentValue.omitted();
        private ArgumentValue<Integer> extraPointsMade = ArgumentValue.omitted();
        private ArgumentValue<Integer> extraPointsAttempted = ArgumentValue.omitted();
        private ArgumentValue<Integer> punts = ArgumentValue.omitted();
        private ArgumentValue<Integer> puntYards = ArgumentValue.omitted();
        private ArgumentValue<Integer> longestPunt = ArgumentValue.omitted();
        private ArgumentValue<Integer> puntReturns = ArgumentValue.omitted();
        private ArgumentValue<Integer> puntReturnYards = ArgumentValue.omitted();
        private ArgumentValue<Integer> puntReturnTouchdowns = ArgumentValue.omitted();
        private ArgumentValue<Integer> kickReturns = ArgumentValue.omitted();
        private ArgumentValue<Integer> kickReturnYards = ArgumentValue.omitted();
        private ArgumentValue<Integer> kickReturnTouchdowns = ArgumentValue.omitted();

        private Builder() {}

        public Builder playerId(Long playerId) {
            this.playerId = playerId;
            return this;
        }

        public Builder gameId(Long gameId) {
            this.gameId = gameId;
            return this;
        }

        public Builder fieldGoalsMade(ArgumentValue<Integer> fieldGoalsMade) {
            this.fieldGoalsMade = fieldGoalsMade;
            return this;
        }

        public Builder fieldGoalsAttempted(ArgumentValue<Integer> fieldGoalsAttempted) {
            this.fieldGoalsAttempted = fieldGoalsAttempted;
            return this;
        }

        public Builder longestFieldGoal(ArgumentValue<Integer> longestFieldGoal) {
            this.longestFieldGoal = longestFieldGoal;
            return this;
        }

        public Builder extraPointsMade(ArgumentValue<Integer> extraPointsMade) {
            this.extraPointsMade = extraPointsMade;
            return this;
        }

        public Builder extraPointsAttempted(ArgumentValue<Integer> extraPointsAttempted) {
            this.extraPointsAttempted = extraPointsAttempted;
            return this;
        }

        public Builder punts(ArgumentValue<Integer> punts) {
            this.punts = punts;
            return this;
        }

        public Builder puntYards(ArgumentValue<Integer> puntYards) {
            this.puntYards = puntYards;
            return this;
        }

        public Builder longestPunt(ArgumentValue<Integer> longestPunt) {
            this.longestPunt = longestPunt;
            return this;
        }

        public Builder puntReturns(ArgumentValue<Integer> puntReturns) {
            this.puntReturns = puntReturns;
            return this;
        }

        public Builder puntReturnYards(ArgumentValue<Integer> puntReturnYards) {
            this.puntReturnYards = puntReturnYards;
            return this;
        }

        public Builder puntReturnTouchdowns(ArgumentValue<Integer> puntReturnTouchdowns) {
            this.puntReturnTouchdowns = puntReturnTouchdowns;
            return this;
        }

        public Builder kickReturns(ArgumentValue<Integer> kickReturns) {
            this.kickReturns = kickReturns;
            return this;
        }

        public Builder kickReturnYards(ArgumentValue<Integer> kickReturnYards) {
            this.kickReturnYards = kickReturnYards;
            return this;
        }

        public Builder kickReturnTouchdowns(ArgumentValue<Integer> kickReturnTouchdowns) {
            this.kickReturnTouchdowns = kickReturnTouchdowns;
            return this;
        }

        public FootballSpecialTeamsStatsSaveRequest build() {
            return new FootballSpecialTeamsStatsSaveRequest(this);
        }
    }
}
