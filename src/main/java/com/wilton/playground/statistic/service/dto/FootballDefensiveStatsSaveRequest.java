package com.wilton.playground.statistic.service.dto;

import org.springframework.graphql.data.ArgumentValue;

public class FootballDefensiveStatsSaveRequest extends AbstractStatisticSaveRequest {
    private final ArgumentValue<Integer> soloTackles;
    private final ArgumentValue<Integer> assistedTackles;
    private final ArgumentValue<Integer> sacks;
    private final ArgumentValue<Integer> tacklesForLoss;
    private final ArgumentValue<Integer> passesDefended;
    private final ArgumentValue<Integer> interceptions;
    private final ArgumentValue<Integer> interceptionReturnYards;
    private final ArgumentValue<Integer> interceptionReturnTouchdowns;
    private final ArgumentValue<Integer> forcedFumbles;
    private final ArgumentValue<Integer> fumbleRecoveries;
    private final ArgumentValue<Integer> fumbleReturnYards;
    private final ArgumentValue<Integer> fumbleReturnTouchdowns;
    private final ArgumentValue<Integer> safeties;

    private FootballDefensiveStatsSaveRequest(Builder builder) {
        super(builder.playerId, builder.gameId);
        this.soloTackles = builder.soloTackles;
        this.assistedTackles = builder.assistedTackles;
        this.sacks = builder.sacks;
        this.tacklesForLoss = builder.tacklesForLoss;
        this.passesDefended = builder.passesDefended;
        this.interceptions = builder.interceptions;
        this.interceptionReturnYards = builder.interceptionReturnYards;
        this.interceptionReturnTouchdowns = builder.interceptionReturnTouchdowns;
        this.forcedFumbles = builder.forcedFumbles;
        this.fumbleRecoveries = builder.fumbleRecoveries;
        this.fumbleReturnYards = builder.fumbleReturnYards;
        this.fumbleReturnTouchdowns = builder.fumbleReturnTouchdowns;
        this.safeties = builder.safeties;
    }

    public ArgumentValue<Integer> getSoloTackles() {
        return soloTackles;
    }

    public ArgumentValue<Integer> getAssistedTackles() {
        return assistedTackles;
    }

    public ArgumentValue<Integer> getSacks() {
        return sacks;
    }

    public ArgumentValue<Integer> getTacklesForLoss() {
        return tacklesForLoss;
    }

    public ArgumentValue<Integer> getPassesDefended() {
        return passesDefended;
    }

    public ArgumentValue<Integer> getInterceptions() {
        return interceptions;
    }

    public ArgumentValue<Integer> getInterceptionReturnYards() {
        return interceptionReturnYards;
    }

    public ArgumentValue<Integer> getInterceptionReturnTouchdowns() {
        return interceptionReturnTouchdowns;
    }

    public ArgumentValue<Integer> getForcedFumbles() {
        return forcedFumbles;
    }

    public ArgumentValue<Integer> getFumbleRecoveries() {
        return fumbleRecoveries;
    }

    public ArgumentValue<Integer> getFumbleReturnYards() {
        return fumbleReturnYards;
    }

    public ArgumentValue<Integer> getFumbleReturnTouchdowns() {
        return fumbleReturnTouchdowns;
    }

    public ArgumentValue<Integer> getSafeties() {
        return safeties;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private Long playerId;
        private Long gameId;
        private ArgumentValue<Integer> soloTackles = ArgumentValue.omitted();
        private ArgumentValue<Integer> assistedTackles = ArgumentValue.omitted();
        private ArgumentValue<Integer> sacks = ArgumentValue.omitted();
        private ArgumentValue<Integer> tacklesForLoss = ArgumentValue.omitted();
        private ArgumentValue<Integer> passesDefended = ArgumentValue.omitted();
        private ArgumentValue<Integer> interceptions = ArgumentValue.omitted();
        private ArgumentValue<Integer> interceptionReturnYards = ArgumentValue.omitted();
        private ArgumentValue<Integer> interceptionReturnTouchdowns = ArgumentValue.omitted();
        private ArgumentValue<Integer> forcedFumbles = ArgumentValue.omitted();
        private ArgumentValue<Integer> fumbleRecoveries = ArgumentValue.omitted();
        private ArgumentValue<Integer> fumbleReturnYards = ArgumentValue.omitted();
        private ArgumentValue<Integer> fumbleReturnTouchdowns = ArgumentValue.omitted();
        private ArgumentValue<Integer> safeties = ArgumentValue.omitted();

        private Builder() {}

        public Builder playerId(Long playerId) {
            this.playerId = playerId;
            return this;
        }

        public Builder gameId(Long gameId) {
            this.gameId = gameId;
            return this;
        }

        public Builder soloTackles(ArgumentValue<Integer> soloTackles) {
            this.soloTackles = soloTackles;
            return this;
        }

        public Builder assistedTackles(ArgumentValue<Integer> assistedTackles) {
            this.assistedTackles = assistedTackles;
            return this;
        }

        public Builder sacks(ArgumentValue<Integer> sacks) {
            this.sacks = sacks;
            return this;
        }

        public Builder tacklesForLoss(ArgumentValue<Integer> tacklesForLoss) {
            this.tacklesForLoss = tacklesForLoss;
            return this;
        }

        public Builder passesDefended(ArgumentValue<Integer> passesDefended) {
            this.passesDefended = passesDefended;
            return this;
        }

        public Builder interceptions(ArgumentValue<Integer> interceptions) {
            this.interceptions = interceptions;
            return this;
        }

        public Builder interceptionReturnYards(ArgumentValue<Integer> interceptionReturnYards) {
            this.interceptionReturnYards = interceptionReturnYards;
            return this;
        }

        public Builder interceptionReturnTouchdowns(ArgumentValue<Integer> interceptionReturnTouchdowns) {
            this.interceptionReturnTouchdowns = interceptionReturnTouchdowns;
            return this;
        }

        public Builder forcedFumbles(ArgumentValue<Integer> forcedFumbles) {
            this.forcedFumbles = forcedFumbles;
            return this;
        }

        public Builder fumbleRecoveries(ArgumentValue<Integer> fumbleRecoveries) {
            this.fumbleRecoveries = fumbleRecoveries;
            return this;
        }

        public Builder fumbleReturnYards(ArgumentValue<Integer> fumbleReturnYards) {
            this.fumbleReturnYards = fumbleReturnYards;
            return this;
        }

        public Builder fumbleReturnTouchdowns(ArgumentValue<Integer> fumbleReturnTouchdowns) {
            this.fumbleReturnTouchdowns = fumbleReturnTouchdowns;
            return this;
        }

        public Builder safeties(ArgumentValue<Integer> safeties) {
            this.safeties = safeties;
            return this;
        }

        public FootballDefensiveStatsSaveRequest build() {
            return new FootballDefensiveStatsSaveRequest(this);
        }
    }
}
