package com.wilton.playground.statistic.service.dto;

import org.springframework.graphql.data.ArgumentValue;

public class BaseballFieldingStatsSaveRequest extends AbstractStatisticSaveRequest {
    private final ArgumentValue<Integer> putouts;
    private final ArgumentValue<Integer> assists;
    private final ArgumentValue<Integer> errors;

    private BaseballFieldingStatsSaveRequest(Builder builder) {
        super(builder.userId, builder.gameId);
        this.putouts = builder.putouts;
        this.assists = builder.assists;
        this.errors = builder.errors;
    }

    public ArgumentValue<Integer> getPutouts() {
        return putouts;
    }

    public ArgumentValue<Integer> getAssists() {
        return assists;
    }

    public ArgumentValue<Integer> getErrors() {
        return errors;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private Long userId;
        private Long gameId;
        private ArgumentValue<Integer> putouts = ArgumentValue.omitted();
        private ArgumentValue<Integer> assists = ArgumentValue.omitted();
        private ArgumentValue<Integer> errors = ArgumentValue.omitted();

        private Builder() {}

        public Builder userId(Long userId) {
            this.userId = userId;
            return this;
        }

        public Builder gameId(Long gameId) {
            this.gameId = gameId;
            return this;
        }

        public Builder putouts(ArgumentValue<Integer> putouts) {
            this.putouts = putouts;
            return this;
        }

        public Builder assists(ArgumentValue<Integer> assists) {
            this.assists = assists;
            return this;
        }

        public Builder errors(ArgumentValue<Integer> errors) {
            this.errors = errors;
            return this;
        }

        public BaseballFieldingStatsSaveRequest build() {
            return new BaseballFieldingStatsSaveRequest(this);
        }
    }
}
