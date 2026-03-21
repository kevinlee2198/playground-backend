package com.wilton.playground.statistic.service.dto;

import org.springframework.graphql.data.ArgumentValue;

public class VolleyballStatisticsSaveRequest extends AbstractStatisticSaveRequest {
    private final ArgumentValue<Integer> kills;
    private final ArgumentValue<Integer> attackErrors;
    private final ArgumentValue<Integer> attackAttempts;
    private final ArgumentValue<Integer> aces;
    private final ArgumentValue<Integer> serviceErrors;
    private final ArgumentValue<Integer> blocks;
    private final ArgumentValue<Integer> blockErrors;
    private final ArgumentValue<Integer> digs;
    private final ArgumentValue<Integer> receptionErrors;
    private final ArgumentValue<Integer> assists;

    private VolleyballStatisticsSaveRequest(Builder builder) {
        super(builder.playerId, builder.gameId);
        this.kills = builder.kills;
        this.attackErrors = builder.attackErrors;
        this.attackAttempts = builder.attackAttempts;
        this.aces = builder.aces;
        this.serviceErrors = builder.serviceErrors;
        this.blocks = builder.blocks;
        this.blockErrors = builder.blockErrors;
        this.digs = builder.digs;
        this.receptionErrors = builder.receptionErrors;
        this.assists = builder.assists;
    }

    public ArgumentValue<Integer> getKills() {
        return kills;
    }

    public ArgumentValue<Integer> getAttackErrors() {
        return attackErrors;
    }

    public ArgumentValue<Integer> getAttackAttempts() {
        return attackAttempts;
    }

    public ArgumentValue<Integer> getAces() {
        return aces;
    }

    public ArgumentValue<Integer> getServiceErrors() {
        return serviceErrors;
    }

    public ArgumentValue<Integer> getBlocks() {
        return blocks;
    }

    public ArgumentValue<Integer> getBlockErrors() {
        return blockErrors;
    }

    public ArgumentValue<Integer> getDigs() {
        return digs;
    }

    public ArgumentValue<Integer> getReceptionErrors() {
        return receptionErrors;
    }

    public ArgumentValue<Integer> getAssists() {
        return assists;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private Long playerId;
        private Long gameId;
        private ArgumentValue<Integer> kills = ArgumentValue.omitted();
        private ArgumentValue<Integer> attackErrors = ArgumentValue.omitted();
        private ArgumentValue<Integer> attackAttempts = ArgumentValue.omitted();
        private ArgumentValue<Integer> aces = ArgumentValue.omitted();
        private ArgumentValue<Integer> serviceErrors = ArgumentValue.omitted();
        private ArgumentValue<Integer> blocks = ArgumentValue.omitted();
        private ArgumentValue<Integer> blockErrors = ArgumentValue.omitted();
        private ArgumentValue<Integer> digs = ArgumentValue.omitted();
        private ArgumentValue<Integer> receptionErrors = ArgumentValue.omitted();
        private ArgumentValue<Integer> assists = ArgumentValue.omitted();

        private Builder() {}

        public Builder playerId(Long playerId) {
            this.playerId = playerId;
            return this;
        }

        public Builder gameId(Long gameId) {
            this.gameId = gameId;
            return this;
        }

        public Builder kills(ArgumentValue<Integer> kills) {
            this.kills = kills;
            return this;
        }

        public Builder attackErrors(ArgumentValue<Integer> attackErrors) {
            this.attackErrors = attackErrors;
            return this;
        }

        public Builder attackAttempts(ArgumentValue<Integer> attackAttempts) {
            this.attackAttempts = attackAttempts;
            return this;
        }

        public Builder aces(ArgumentValue<Integer> aces) {
            this.aces = aces;
            return this;
        }

        public Builder serviceErrors(ArgumentValue<Integer> serviceErrors) {
            this.serviceErrors = serviceErrors;
            return this;
        }

        public Builder blocks(ArgumentValue<Integer> blocks) {
            this.blocks = blocks;
            return this;
        }

        public Builder blockErrors(ArgumentValue<Integer> blockErrors) {
            this.blockErrors = blockErrors;
            return this;
        }

        public Builder digs(ArgumentValue<Integer> digs) {
            this.digs = digs;
            return this;
        }

        public Builder receptionErrors(ArgumentValue<Integer> receptionErrors) {
            this.receptionErrors = receptionErrors;
            return this;
        }

        public Builder assists(ArgumentValue<Integer> assists) {
            this.assists = assists;
            return this;
        }

        public VolleyballStatisticsSaveRequest build() {
            return new VolleyballStatisticsSaveRequest(this);
        }
    }
}
