package com.wilton.playground.statistic.service.dto;

import org.springframework.graphql.data.ArgumentValue;

public class PickleballStatisticsSaveRequest extends AbstractStatisticSaveRequest {
    private final ArgumentValue<Integer> aces;
    private final ArgumentValue<Integer> faults;
    private final ArgumentValue<Integer> doubleFaults;
    private final ArgumentValue<Integer> pointsWon;
    private final ArgumentValue<Integer> winners;
    private final ArgumentValue<Integer> unforcedErrors;
    private final ArgumentValue<Integer> forcedErrors;
    private final ArgumentValue<Integer> dinks;
    private final ArgumentValue<Integer> drives;
    private final ArgumentValue<Integer> drops;
    private final ArgumentValue<Integer> lobs;
    private final ArgumentValue<Integer> volleys;
    private final ArgumentValue<Integer> overheads;

    private PickleballStatisticsSaveRequest(Builder builder) {
        super(builder.playerId, builder.gameId);
        this.aces = builder.aces;
        this.faults = builder.faults;
        this.doubleFaults = builder.doubleFaults;
        this.pointsWon = builder.pointsWon;
        this.winners = builder.winners;
        this.unforcedErrors = builder.unforcedErrors;
        this.forcedErrors = builder.forcedErrors;
        this.dinks = builder.dinks;
        this.drives = builder.drives;
        this.drops = builder.drops;
        this.lobs = builder.lobs;
        this.volleys = builder.volleys;
        this.overheads = builder.overheads;
    }

    public ArgumentValue<Integer> getAces() {
        return aces;
    }

    public ArgumentValue<Integer> getFaults() {
        return faults;
    }

    public ArgumentValue<Integer> getDoubleFaults() {
        return doubleFaults;
    }

    public ArgumentValue<Integer> getPointsWon() {
        return pointsWon;
    }

    public ArgumentValue<Integer> getWinners() {
        return winners;
    }

    public ArgumentValue<Integer> getUnforcedErrors() {
        return unforcedErrors;
    }

    public ArgumentValue<Integer> getForcedErrors() {
        return forcedErrors;
    }

    public ArgumentValue<Integer> getDinks() {
        return dinks;
    }

    public ArgumentValue<Integer> getDrives() {
        return drives;
    }

    public ArgumentValue<Integer> getDrops() {
        return drops;
    }

    public ArgumentValue<Integer> getLobs() {
        return lobs;
    }

    public ArgumentValue<Integer> getVolleys() {
        return volleys;
    }

    public ArgumentValue<Integer> getOverheads() {
        return overheads;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private Long playerId;
        private Long gameId;
        private ArgumentValue<Integer> aces = ArgumentValue.omitted();
        private ArgumentValue<Integer> faults = ArgumentValue.omitted();
        private ArgumentValue<Integer> doubleFaults = ArgumentValue.omitted();
        private ArgumentValue<Integer> pointsWon = ArgumentValue.omitted();
        private ArgumentValue<Integer> winners = ArgumentValue.omitted();
        private ArgumentValue<Integer> unforcedErrors = ArgumentValue.omitted();
        private ArgumentValue<Integer> forcedErrors = ArgumentValue.omitted();
        private ArgumentValue<Integer> dinks = ArgumentValue.omitted();
        private ArgumentValue<Integer> drives = ArgumentValue.omitted();
        private ArgumentValue<Integer> drops = ArgumentValue.omitted();
        private ArgumentValue<Integer> lobs = ArgumentValue.omitted();
        private ArgumentValue<Integer> volleys = ArgumentValue.omitted();
        private ArgumentValue<Integer> overheads = ArgumentValue.omitted();

        private Builder() {}

        public Builder playerId(Long playerId) {
            this.playerId = playerId;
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

        public Builder faults(ArgumentValue<Integer> faults) {
            this.faults = faults;
            return this;
        }

        public Builder doubleFaults(ArgumentValue<Integer> doubleFaults) {
            this.doubleFaults = doubleFaults;
            return this;
        }

        public Builder pointsWon(ArgumentValue<Integer> pointsWon) {
            this.pointsWon = pointsWon;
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

        public Builder forcedErrors(ArgumentValue<Integer> forcedErrors) {
            this.forcedErrors = forcedErrors;
            return this;
        }

        public Builder dinks(ArgumentValue<Integer> dinks) {
            this.dinks = dinks;
            return this;
        }

        public Builder drives(ArgumentValue<Integer> drives) {
            this.drives = drives;
            return this;
        }

        public Builder drops(ArgumentValue<Integer> drops) {
            this.drops = drops;
            return this;
        }

        public Builder lobs(ArgumentValue<Integer> lobs) {
            this.lobs = lobs;
            return this;
        }

        public Builder volleys(ArgumentValue<Integer> volleys) {
            this.volleys = volleys;
            return this;
        }

        public Builder overheads(ArgumentValue<Integer> overheads) {
            this.overheads = overheads;
            return this;
        }

        public PickleballStatisticsSaveRequest build() {
            return new PickleballStatisticsSaveRequest(this);
        }
    }
}
