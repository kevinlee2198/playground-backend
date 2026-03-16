package com.wilton.playground.statistic.service.dto;

import org.springframework.graphql.data.ArgumentValue;

public class FootballOffensiveStatsSaveRequest extends AbstractStatisticSaveRequest {
    private final ArgumentValue<Integer> completions;
    private final ArgumentValue<Integer> passAttempts;
    private final ArgumentValue<Integer> passingYards;
    private final ArgumentValue<Integer> passingTouchdowns;
    private final ArgumentValue<Integer> interceptionsThrown;
    private final ArgumentValue<Integer> sacksTaken;
    private final ArgumentValue<Integer> sackYardsLost;
    private final ArgumentValue<Integer> rushAttempts;
    private final ArgumentValue<Integer> rushingYards;
    private final ArgumentValue<Integer> rushingTouchdowns;
    private final ArgumentValue<Integer> fumbles;
    private final ArgumentValue<Integer> fumblesLost;
    private final ArgumentValue<Integer> receptions;
    private final ArgumentValue<Integer> targets;
    private final ArgumentValue<Integer> receivingYards;
    private final ArgumentValue<Integer> receivingTouchdowns;

    private FootballOffensiveStatsSaveRequest(Builder builder) {
        super(builder.playerId, builder.gameId);
        this.completions = builder.completions;
        this.passAttempts = builder.passAttempts;
        this.passingYards = builder.passingYards;
        this.passingTouchdowns = builder.passingTouchdowns;
        this.interceptionsThrown = builder.interceptionsThrown;
        this.sacksTaken = builder.sacksTaken;
        this.sackYardsLost = builder.sackYardsLost;
        this.rushAttempts = builder.rushAttempts;
        this.rushingYards = builder.rushingYards;
        this.rushingTouchdowns = builder.rushingTouchdowns;
        this.fumbles = builder.fumbles;
        this.fumblesLost = builder.fumblesLost;
        this.receptions = builder.receptions;
        this.targets = builder.targets;
        this.receivingYards = builder.receivingYards;
        this.receivingTouchdowns = builder.receivingTouchdowns;
    }

    public ArgumentValue<Integer> getCompletions() {
        return completions;
    }

    public ArgumentValue<Integer> getPassAttempts() {
        return passAttempts;
    }

    public ArgumentValue<Integer> getPassingYards() {
        return passingYards;
    }

    public ArgumentValue<Integer> getPassingTouchdowns() {
        return passingTouchdowns;
    }

    public ArgumentValue<Integer> getInterceptionsThrown() {
        return interceptionsThrown;
    }

    public ArgumentValue<Integer> getSacksTaken() {
        return sacksTaken;
    }

    public ArgumentValue<Integer> getSackYardsLost() {
        return sackYardsLost;
    }

    public ArgumentValue<Integer> getRushAttempts() {
        return rushAttempts;
    }

    public ArgumentValue<Integer> getRushingYards() {
        return rushingYards;
    }

    public ArgumentValue<Integer> getRushingTouchdowns() {
        return rushingTouchdowns;
    }

    public ArgumentValue<Integer> getFumbles() {
        return fumbles;
    }

    public ArgumentValue<Integer> getFumblesLost() {
        return fumblesLost;
    }

    public ArgumentValue<Integer> getReceptions() {
        return receptions;
    }

    public ArgumentValue<Integer> getTargets() {
        return targets;
    }

    public ArgumentValue<Integer> getReceivingYards() {
        return receivingYards;
    }

    public ArgumentValue<Integer> getReceivingTouchdowns() {
        return receivingTouchdowns;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private Long playerId;
        private Long gameId;
        private ArgumentValue<Integer> completions = ArgumentValue.omitted();
        private ArgumentValue<Integer> passAttempts = ArgumentValue.omitted();
        private ArgumentValue<Integer> passingYards = ArgumentValue.omitted();
        private ArgumentValue<Integer> passingTouchdowns = ArgumentValue.omitted();
        private ArgumentValue<Integer> interceptionsThrown = ArgumentValue.omitted();
        private ArgumentValue<Integer> sacksTaken = ArgumentValue.omitted();
        private ArgumentValue<Integer> sackYardsLost = ArgumentValue.omitted();
        private ArgumentValue<Integer> rushAttempts = ArgumentValue.omitted();
        private ArgumentValue<Integer> rushingYards = ArgumentValue.omitted();
        private ArgumentValue<Integer> rushingTouchdowns = ArgumentValue.omitted();
        private ArgumentValue<Integer> fumbles = ArgumentValue.omitted();
        private ArgumentValue<Integer> fumblesLost = ArgumentValue.omitted();
        private ArgumentValue<Integer> receptions = ArgumentValue.omitted();
        private ArgumentValue<Integer> targets = ArgumentValue.omitted();
        private ArgumentValue<Integer> receivingYards = ArgumentValue.omitted();
        private ArgumentValue<Integer> receivingTouchdowns = ArgumentValue.omitted();

        private Builder() {}

        public Builder playerId(Long playerId) {
            this.playerId = playerId;
            return this;
        }

        public Builder gameId(Long gameId) {
            this.gameId = gameId;
            return this;
        }

        public Builder completions(ArgumentValue<Integer> completions) {
            this.completions = completions;
            return this;
        }

        public Builder passAttempts(ArgumentValue<Integer> passAttempts) {
            this.passAttempts = passAttempts;
            return this;
        }

        public Builder passingYards(ArgumentValue<Integer> passingYards) {
            this.passingYards = passingYards;
            return this;
        }

        public Builder passingTouchdowns(ArgumentValue<Integer> passingTouchdowns) {
            this.passingTouchdowns = passingTouchdowns;
            return this;
        }

        public Builder interceptionsThrown(ArgumentValue<Integer> interceptionsThrown) {
            this.interceptionsThrown = interceptionsThrown;
            return this;
        }

        public Builder sacksTaken(ArgumentValue<Integer> sacksTaken) {
            this.sacksTaken = sacksTaken;
            return this;
        }

        public Builder sackYardsLost(ArgumentValue<Integer> sackYardsLost) {
            this.sackYardsLost = sackYardsLost;
            return this;
        }

        public Builder rushAttempts(ArgumentValue<Integer> rushAttempts) {
            this.rushAttempts = rushAttempts;
            return this;
        }

        public Builder rushingYards(ArgumentValue<Integer> rushingYards) {
            this.rushingYards = rushingYards;
            return this;
        }

        public Builder rushingTouchdowns(ArgumentValue<Integer> rushingTouchdowns) {
            this.rushingTouchdowns = rushingTouchdowns;
            return this;
        }

        public Builder fumbles(ArgumentValue<Integer> fumbles) {
            this.fumbles = fumbles;
            return this;
        }

        public Builder fumblesLost(ArgumentValue<Integer> fumblesLost) {
            this.fumblesLost = fumblesLost;
            return this;
        }

        public Builder receptions(ArgumentValue<Integer> receptions) {
            this.receptions = receptions;
            return this;
        }

        public Builder targets(ArgumentValue<Integer> targets) {
            this.targets = targets;
            return this;
        }

        public Builder receivingYards(ArgumentValue<Integer> receivingYards) {
            this.receivingYards = receivingYards;
            return this;
        }

        public Builder receivingTouchdowns(ArgumentValue<Integer> receivingTouchdowns) {
            this.receivingTouchdowns = receivingTouchdowns;
            return this;
        }

        public FootballOffensiveStatsSaveRequest build() {
            return new FootballOffensiveStatsSaveRequest(this);
        }
    }
}
