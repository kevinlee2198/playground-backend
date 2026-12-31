package com.wilton.playground.core.controller.dto;

public record GameResultGraphQLDto(GameResultState state, boolean isStated) {

    public enum GameResultState {
        NOT_CONFIRMED,
        FINAL,
        FORFEIT
    }
}
