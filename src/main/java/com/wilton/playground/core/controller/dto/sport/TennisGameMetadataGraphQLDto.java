package com.wilton.playground.core.controller.dto.sport;

import com.wilton.playground.common.core.SportType.SportSubtype;

public class TennisGameMetadataGraphQLDto {
    private SportSubtype subtype;
    private int bestOf;
    private boolean tiebreakFinalSet;

    public SportSubtype getSubtype() {
        return subtype;
    }

    public void setSubtype(SportSubtype subtype) {
        this.subtype = subtype;
    }

    public int getBestOf() {
        return bestOf;
    }

    public void setBestOf(int bestOf) {
        this.bestOf = bestOf;
    }

    public boolean isTiebreakFinalSet() {
        return tiebreakFinalSet;
    }

    public void setTiebreakFinalSet(boolean tiebreakFinalSet) {
        this.tiebreakFinalSet = tiebreakFinalSet;
    }
}
