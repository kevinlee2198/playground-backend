package com.wilton.playground.core.controller.dto.sport;

import java.util.List;

public class TennisParticipantMetadataGraphQLDto {
    private int setsWon;
    private List<TennisSetScoreGraphQLDto> sets;

    public int getSetsWon() {
        return setsWon;
    }

    public void setSetsWon(int setsWon) {
        this.setsWon = setsWon;
    }

    public List<TennisSetScoreGraphQLDto> getSets() {
        return sets;
    }

    public void setSets(List<TennisSetScoreGraphQLDto> sets) {
        this.sets = sets;
    }
}
