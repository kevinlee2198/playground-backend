package com.wilton.playground.core.controller.dto.sport;

public class TennisSetScoreGraphQLDto {
    private int gamesWon;
    private Integer tiebreakPoints;

    public int getGamesWon() {
        return gamesWon;
    }

    public void setGamesWon(int gamesWon) {
        this.gamesWon = gamesWon;
    }

    public Integer getTiebreakPoints() {
        return tiebreakPoints;
    }

    public void setTiebreakPoints(Integer tiebreakPoints) {
        this.tiebreakPoints = tiebreakPoints;
    }
}
