package com.wilton.playground.core.service;

public sealed interface GameQuestion {

    Long gameId();

    record OfGame(Long gameId, GameAction action) implements GameQuestion {}

    record OfSide(Long gameId, Long sideId, GameSideAction action) implements GameQuestion {}

    record Declining(Long gameId) implements GameQuestion {}

    static GameQuestion ofGame(Long gameId, GameAction action) {
        return new OfGame(gameId, action);
    }

    static GameQuestion ofSide(Long gameId, Long sideId, GameSideAction action) {
        return new OfSide(gameId, sideId, action);
    }

    static GameQuestion declining(Long gameId) {
        return new Declining(gameId);
    }
}
