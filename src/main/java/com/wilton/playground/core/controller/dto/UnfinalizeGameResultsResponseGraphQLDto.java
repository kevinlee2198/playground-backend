package com.wilton.playground.core.controller.dto;

public class UnfinalizeGameResultsResponseGraphQLDto {
    private GameGraphQLDto game;

    public GameGraphQLDto getGame() {
        return game;
    }

    public void setGame(GameGraphQLDto game) {
        this.game = game;
    }
}
