package com.wilton.playground.statistic.service.dto;

import org.springframework.graphql.data.ArgumentValue;

public class BaseballBattingStatsSaveRequest extends AbstractStatisticSaveRequest {
    private final ArgumentValue<Integer> atBats;
    private final ArgumentValue<Integer> runs;
    private final ArgumentValue<Integer> hits;
    private final ArgumentValue<Integer> doubles;
    private final ArgumentValue<Integer> triples;
    private final ArgumentValue<Integer> homeRuns;
    private final ArgumentValue<Integer> rbi;
    private final ArgumentValue<Integer> walks;
    private final ArgumentValue<Integer> strikeouts;
    private final ArgumentValue<Integer> stolenBases;
    private final ArgumentValue<Integer> caughtStealing;
    private final ArgumentValue<Integer> hitByPitch;
    private final ArgumentValue<Integer> sacrifices;

    private BaseballBattingStatsSaveRequest(Builder builder) {
        super(builder.playerId, builder.gameId);
        this.atBats = builder.atBats;
        this.runs = builder.runs;
        this.hits = builder.hits;
        this.doubles = builder.doubles;
        this.triples = builder.triples;
        this.homeRuns = builder.homeRuns;
        this.rbi = builder.rbi;
        this.walks = builder.walks;
        this.strikeouts = builder.strikeouts;
        this.stolenBases = builder.stolenBases;
        this.caughtStealing = builder.caughtStealing;
        this.hitByPitch = builder.hitByPitch;
        this.sacrifices = builder.sacrifices;
    }

    public ArgumentValue<Integer> getAtBats() {
        return atBats;
    }

    public ArgumentValue<Integer> getRuns() {
        return runs;
    }

    public ArgumentValue<Integer> getHits() {
        return hits;
    }

    public ArgumentValue<Integer> getDoubles() {
        return doubles;
    }

    public ArgumentValue<Integer> getTriples() {
        return triples;
    }

    public ArgumentValue<Integer> getHomeRuns() {
        return homeRuns;
    }

    public ArgumentValue<Integer> getRbi() {
        return rbi;
    }

    public ArgumentValue<Integer> getWalks() {
        return walks;
    }

    public ArgumentValue<Integer> getStrikeouts() {
        return strikeouts;
    }

    public ArgumentValue<Integer> getStolenBases() {
        return stolenBases;
    }

    public ArgumentValue<Integer> getCaughtStealing() {
        return caughtStealing;
    }

    public ArgumentValue<Integer> getHitByPitch() {
        return hitByPitch;
    }

    public ArgumentValue<Integer> getSacrifices() {
        return sacrifices;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private Long playerId;
        private Long gameId;
        private ArgumentValue<Integer> atBats = ArgumentValue.omitted();
        private ArgumentValue<Integer> runs = ArgumentValue.omitted();
        private ArgumentValue<Integer> hits = ArgumentValue.omitted();
        private ArgumentValue<Integer> doubles = ArgumentValue.omitted();
        private ArgumentValue<Integer> triples = ArgumentValue.omitted();
        private ArgumentValue<Integer> homeRuns = ArgumentValue.omitted();
        private ArgumentValue<Integer> rbi = ArgumentValue.omitted();
        private ArgumentValue<Integer> walks = ArgumentValue.omitted();
        private ArgumentValue<Integer> strikeouts = ArgumentValue.omitted();
        private ArgumentValue<Integer> stolenBases = ArgumentValue.omitted();
        private ArgumentValue<Integer> caughtStealing = ArgumentValue.omitted();
        private ArgumentValue<Integer> hitByPitch = ArgumentValue.omitted();
        private ArgumentValue<Integer> sacrifices = ArgumentValue.omitted();

        private Builder() {}

        public Builder playerId(Long playerId) {
            this.playerId = playerId;
            return this;
        }

        public Builder gameId(Long gameId) {
            this.gameId = gameId;
            return this;
        }

        public Builder atBats(ArgumentValue<Integer> atBats) {
            this.atBats = atBats;
            return this;
        }

        public Builder runs(ArgumentValue<Integer> runs) {
            this.runs = runs;
            return this;
        }

        public Builder hits(ArgumentValue<Integer> hits) {
            this.hits = hits;
            return this;
        }

        public Builder doubles(ArgumentValue<Integer> doubles) {
            this.doubles = doubles;
            return this;
        }

        public Builder triples(ArgumentValue<Integer> triples) {
            this.triples = triples;
            return this;
        }

        public Builder homeRuns(ArgumentValue<Integer> homeRuns) {
            this.homeRuns = homeRuns;
            return this;
        }

        public Builder rbi(ArgumentValue<Integer> rbi) {
            this.rbi = rbi;
            return this;
        }

        public Builder walks(ArgumentValue<Integer> walks) {
            this.walks = walks;
            return this;
        }

        public Builder strikeouts(ArgumentValue<Integer> strikeouts) {
            this.strikeouts = strikeouts;
            return this;
        }

        public Builder stolenBases(ArgumentValue<Integer> stolenBases) {
            this.stolenBases = stolenBases;
            return this;
        }

        public Builder caughtStealing(ArgumentValue<Integer> caughtStealing) {
            this.caughtStealing = caughtStealing;
            return this;
        }

        public Builder hitByPitch(ArgumentValue<Integer> hitByPitch) {
            this.hitByPitch = hitByPitch;
            return this;
        }

        public Builder sacrifices(ArgumentValue<Integer> sacrifices) {
            this.sacrifices = sacrifices;
            return this;
        }

        public BaseballBattingStatsSaveRequest build() {
            return new BaseballBattingStatsSaveRequest(this);
        }
    }
}
