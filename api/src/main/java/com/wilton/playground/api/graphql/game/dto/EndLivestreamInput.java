package com.wilton.playground.api.graphql.game.dto;

// todo - convert to record
public class EndLivestreamInput {
    private Long gameId;

    public EndLivestreamInput() {
    }

    public EndLivestreamInput(Long gameId) {
        this.gameId = gameId;
    }

    public Long gameId() {
        return gameId;
    }

    public void setGameId(Long gameId) {
        this.gameId = gameId;
    }
}
