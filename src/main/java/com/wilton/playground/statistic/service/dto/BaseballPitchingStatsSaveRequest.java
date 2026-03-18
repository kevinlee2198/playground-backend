package com.wilton.playground.statistic.service.dto;

import org.springframework.graphql.data.ArgumentValue;

public class BaseballPitchingStatsSaveRequest extends AbstractStatisticSaveRequest {
    private final ArgumentValue<Integer> inningsPitchedThirds;
    private final ArgumentValue<Integer> hitsAllowed;
    private final ArgumentValue<Integer> runsAllowed;
    private final ArgumentValue<Integer> earnedRuns;
    private final ArgumentValue<Integer> walks;
    private final ArgumentValue<Integer> strikeouts;
    private final ArgumentValue<Integer> homeRunsAllowed;
    private final ArgumentValue<Integer> hitBatsmen;
    private final ArgumentValue<Integer> wildPitches;
    private final ArgumentValue<Integer> pitchCount;
    private final ArgumentValue<Boolean> win;
    private final ArgumentValue<Boolean> loss;
    private final ArgumentValue<Boolean> creditedSave;

    private BaseballPitchingStatsSaveRequest(Builder builder) {
        super(builder.playerId, builder.gameId);
        this.inningsPitchedThirds = builder.inningsPitchedThirds;
        this.hitsAllowed = builder.hitsAllowed;
        this.runsAllowed = builder.runsAllowed;
        this.earnedRuns = builder.earnedRuns;
        this.walks = builder.walks;
        this.strikeouts = builder.strikeouts;
        this.homeRunsAllowed = builder.homeRunsAllowed;
        this.hitBatsmen = builder.hitBatsmen;
        this.wildPitches = builder.wildPitches;
        this.pitchCount = builder.pitchCount;
        this.win = builder.win;
        this.loss = builder.loss;
        this.creditedSave = builder.creditedSave;
    }

    public ArgumentValue<Integer> getInningsPitchedThirds() {
        return inningsPitchedThirds;
    }

    public ArgumentValue<Integer> getHitsAllowed() {
        return hitsAllowed;
    }

    public ArgumentValue<Integer> getRunsAllowed() {
        return runsAllowed;
    }

    public ArgumentValue<Integer> getEarnedRuns() {
        return earnedRuns;
    }

    public ArgumentValue<Integer> getWalks() {
        return walks;
    }

    public ArgumentValue<Integer> getStrikeouts() {
        return strikeouts;
    }

    public ArgumentValue<Integer> getHomeRunsAllowed() {
        return homeRunsAllowed;
    }

    public ArgumentValue<Integer> getHitBatsmen() {
        return hitBatsmen;
    }

    public ArgumentValue<Integer> getWildPitches() {
        return wildPitches;
    }

    public ArgumentValue<Integer> getPitchCount() {
        return pitchCount;
    }

    public ArgumentValue<Boolean> getWin() {
        return win;
    }

    public ArgumentValue<Boolean> getLoss() {
        return loss;
    }

    public ArgumentValue<Boolean> getCreditedSave() {
        return creditedSave;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private Long playerId;
        private Long gameId;
        private ArgumentValue<Integer> inningsPitchedThirds = ArgumentValue.omitted();
        private ArgumentValue<Integer> hitsAllowed = ArgumentValue.omitted();
        private ArgumentValue<Integer> runsAllowed = ArgumentValue.omitted();
        private ArgumentValue<Integer> earnedRuns = ArgumentValue.omitted();
        private ArgumentValue<Integer> walks = ArgumentValue.omitted();
        private ArgumentValue<Integer> strikeouts = ArgumentValue.omitted();
        private ArgumentValue<Integer> homeRunsAllowed = ArgumentValue.omitted();
        private ArgumentValue<Integer> hitBatsmen = ArgumentValue.omitted();
        private ArgumentValue<Integer> wildPitches = ArgumentValue.omitted();
        private ArgumentValue<Integer> pitchCount = ArgumentValue.omitted();
        private ArgumentValue<Boolean> win = ArgumentValue.omitted();
        private ArgumentValue<Boolean> loss = ArgumentValue.omitted();
        private ArgumentValue<Boolean> creditedSave = ArgumentValue.omitted();

        private Builder() {}

        public Builder playerId(Long playerId) {
            this.playerId = playerId;
            return this;
        }

        public Builder gameId(Long gameId) {
            this.gameId = gameId;
            return this;
        }

        public Builder inningsPitchedThirds(ArgumentValue<Integer> inningsPitchedThirds) {
            this.inningsPitchedThirds = inningsPitchedThirds;
            return this;
        }

        public Builder hitsAllowed(ArgumentValue<Integer> hitsAllowed) {
            this.hitsAllowed = hitsAllowed;
            return this;
        }

        public Builder runsAllowed(ArgumentValue<Integer> runsAllowed) {
            this.runsAllowed = runsAllowed;
            return this;
        }

        public Builder earnedRuns(ArgumentValue<Integer> earnedRuns) {
            this.earnedRuns = earnedRuns;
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

        public Builder homeRunsAllowed(ArgumentValue<Integer> homeRunsAllowed) {
            this.homeRunsAllowed = homeRunsAllowed;
            return this;
        }

        public Builder hitBatsmen(ArgumentValue<Integer> hitBatsmen) {
            this.hitBatsmen = hitBatsmen;
            return this;
        }

        public Builder wildPitches(ArgumentValue<Integer> wildPitches) {
            this.wildPitches = wildPitches;
            return this;
        }

        public Builder pitchCount(ArgumentValue<Integer> pitchCount) {
            this.pitchCount = pitchCount;
            return this;
        }

        public Builder win(ArgumentValue<Boolean> win) {
            this.win = win;
            return this;
        }

        public Builder loss(ArgumentValue<Boolean> loss) {
            this.loss = loss;
            return this;
        }

        public Builder creditedSave(ArgumentValue<Boolean> creditedSave) {
            this.creditedSave = creditedSave;
            return this;
        }

        public BaseballPitchingStatsSaveRequest build() {
            return new BaseballPitchingStatsSaveRequest(this);
        }
    }
}
