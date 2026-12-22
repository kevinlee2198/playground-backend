package com.wilton.playground.statistic.service.dto;

import org.springframework.graphql.data.ArgumentValue;

public class TennisStatsSaveRequest extends AbstractStatisticSaveRequest {
    private final ArgumentValue<Integer> aces;
    private final ArgumentValue<Integer> doubleFaults;
    private final ArgumentValue<Integer> firstServesIn;
    private final ArgumentValue<Integer> firstServeAttempts;
    private final ArgumentValue<Integer> firstServePointsWon;
    private final ArgumentValue<Integer> firstServePointsPlayed;
    private final ArgumentValue<Integer> secondServePointsWon;
    private final ArgumentValue<Integer> secondServePointsPlayed;
    private final ArgumentValue<Integer> breakPointsConverted;
    private final ArgumentValue<Integer> breakPointOpportunities;
    private final ArgumentValue<Integer> breakPointsSaved;
    private final ArgumentValue<Integer> breakPointsFaced;
    private final ArgumentValue<Integer> returnPointsWon;
    private final ArgumentValue<Integer> returnPointsPlayed;
    private final ArgumentValue<Integer> winners;
    private final ArgumentValue<Integer> unforcedErrors;
    private final ArgumentValue<Integer> totalPointsWon;

    private TennisStatsSaveRequest(Builder builder) {
        super(builder.userId, builder.gameId);
        this.aces = builder.aces;
        this.doubleFaults = builder.doubleFaults;
        this.firstServesIn = builder.firstServesIn;
        this.firstServeAttempts = builder.firstServeAttempts;
        this.firstServePointsWon = builder.firstServePointsWon;
        this.firstServePointsPlayed = builder.firstServePointsPlayed;
        this.secondServePointsWon = builder.secondServePointsWon;
        this.secondServePointsPlayed = builder.secondServePointsPlayed;
        this.breakPointsConverted = builder.breakPointsConverted;
        this.breakPointOpportunities = builder.breakPointOpportunities;
        this.breakPointsSaved = builder.breakPointsSaved;
        this.breakPointsFaced = builder.breakPointsFaced;
        this.returnPointsWon = builder.returnPointsWon;
        this.returnPointsPlayed = builder.returnPointsPlayed;
        this.winners = builder.winners;
        this.unforcedErrors = builder.unforcedErrors;
        this.totalPointsWon = builder.totalPointsWon;
    }

    public ArgumentValue<Integer> getAces() {
        return aces;
    }

    public ArgumentValue<Integer> getDoubleFaults() {
        return doubleFaults;
    }

    public ArgumentValue<Integer> getFirstServesIn() {
        return firstServesIn;
    }

    public ArgumentValue<Integer> getFirstServeAttempts() {
        return firstServeAttempts;
    }

    public ArgumentValue<Integer> getFirstServePointsWon() {
        return firstServePointsWon;
    }

    public ArgumentValue<Integer> getFirstServePointsPlayed() {
        return firstServePointsPlayed;
    }

    public ArgumentValue<Integer> getSecondServePointsWon() {
        return secondServePointsWon;
    }

    public ArgumentValue<Integer> getSecondServePointsPlayed() {
        return secondServePointsPlayed;
    }

    public ArgumentValue<Integer> getBreakPointsConverted() {
        return breakPointsConverted;
    }

    public ArgumentValue<Integer> getBreakPointOpportunities() {
        return breakPointOpportunities;
    }

    public ArgumentValue<Integer> getBreakPointsSaved() {
        return breakPointsSaved;
    }

    public ArgumentValue<Integer> getBreakPointsFaced() {
        return breakPointsFaced;
    }

    public ArgumentValue<Integer> getReturnPointsWon() {
        return returnPointsWon;
    }

    public ArgumentValue<Integer> getReturnPointsPlayed() {
        return returnPointsPlayed;
    }

    public ArgumentValue<Integer> getWinners() {
        return winners;
    }

    public ArgumentValue<Integer> getUnforcedErrors() {
        return unforcedErrors;
    }

    public ArgumentValue<Integer> getTotalPointsWon() {
        return totalPointsWon;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private Long userId;
        private Long gameId;
        private ArgumentValue<Integer> aces = ArgumentValue.omitted();
        private ArgumentValue<Integer> doubleFaults = ArgumentValue.omitted();
        private ArgumentValue<Integer> firstServesIn = ArgumentValue.omitted();
        private ArgumentValue<Integer> firstServeAttempts = ArgumentValue.omitted();
        private ArgumentValue<Integer> firstServePointsWon = ArgumentValue.omitted();
        private ArgumentValue<Integer> firstServePointsPlayed = ArgumentValue.omitted();
        private ArgumentValue<Integer> secondServePointsWon = ArgumentValue.omitted();
        private ArgumentValue<Integer> secondServePointsPlayed = ArgumentValue.omitted();
        private ArgumentValue<Integer> breakPointsConverted = ArgumentValue.omitted();
        private ArgumentValue<Integer> breakPointOpportunities = ArgumentValue.omitted();
        private ArgumentValue<Integer> breakPointsSaved = ArgumentValue.omitted();
        private ArgumentValue<Integer> breakPointsFaced = ArgumentValue.omitted();
        private ArgumentValue<Integer> returnPointsWon = ArgumentValue.omitted();
        private ArgumentValue<Integer> returnPointsPlayed = ArgumentValue.omitted();
        private ArgumentValue<Integer> winners = ArgumentValue.omitted();
        private ArgumentValue<Integer> unforcedErrors = ArgumentValue.omitted();
        private ArgumentValue<Integer> totalPointsWon = ArgumentValue.omitted();

        private Builder() {}

        public Builder userId(Long userId) {
            this.userId = userId;
            return this;
        }

        public Builder gameId(Long gameId) {
            this.gameId = gameId;
            return this;
        }

        public Builder aces(ArgumentValue<Integer> aces) {
            this.aces = aces;
            return this;
        }

        public Builder doubleFaults(ArgumentValue<Integer> doubleFaults) {
            this.doubleFaults = doubleFaults;
            return this;
        }

        public Builder firstServesIn(ArgumentValue<Integer> firstServesIn) {
            this.firstServesIn = firstServesIn;
            return this;
        }

        public Builder firstServeAttempts(ArgumentValue<Integer> firstServeAttempts) {
            this.firstServeAttempts = firstServeAttempts;
            return this;
        }

        public Builder firstServePointsWon(ArgumentValue<Integer> firstServePointsWon) {
            this.firstServePointsWon = firstServePointsWon;
            return this;
        }

        public Builder firstServePointsPlayed(ArgumentValue<Integer> firstServePointsPlayed) {
            this.firstServePointsPlayed = firstServePointsPlayed;
            return this;
        }

        public Builder secondServePointsWon(ArgumentValue<Integer> secondServePointsWon) {
            this.secondServePointsWon = secondServePointsWon;
            return this;
        }

        public Builder secondServePointsPlayed(ArgumentValue<Integer> secondServePointsPlayed) {
            this.secondServePointsPlayed = secondServePointsPlayed;
            return this;
        }

        public Builder breakPointsConverted(ArgumentValue<Integer> breakPointsConverted) {
            this.breakPointsConverted = breakPointsConverted;
            return this;
        }

        public Builder breakPointOpportunities(ArgumentValue<Integer> breakPointOpportunities) {
            this.breakPointOpportunities = breakPointOpportunities;
            return this;
        }

        public Builder breakPointsSaved(ArgumentValue<Integer> breakPointsSaved) {
            this.breakPointsSaved = breakPointsSaved;
            return this;
        }

        public Builder breakPointsFaced(ArgumentValue<Integer> breakPointsFaced) {
            this.breakPointsFaced = breakPointsFaced;
            return this;
        }

        public Builder returnPointsWon(ArgumentValue<Integer> returnPointsWon) {
            this.returnPointsWon = returnPointsWon;
            return this;
        }

        public Builder returnPointsPlayed(ArgumentValue<Integer> returnPointsPlayed) {
            this.returnPointsPlayed = returnPointsPlayed;
            return this;
        }

        public Builder winners(ArgumentValue<Integer> winners) {
            this.winners = winners;
            return this;
        }

        public Builder unforcedErrors(ArgumentValue<Integer> unforcedErrors) {
            this.unforcedErrors = unforcedErrors;
            return this;
        }

        public Builder totalPointsWon(ArgumentValue<Integer> totalPointsWon) {
            this.totalPointsWon = totalPointsWon;
            return this;
        }

        public TennisStatsSaveRequest build() {
            return new TennisStatsSaveRequest(this);
        }
    }
}
