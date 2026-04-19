package com.wilton.playground.league.exception;

public class ScoreNotEnteredException extends RuntimeException {

    public ScoreNotEnteredException(Long gameId) {
        super("Game " + gameId + " has no score entered");
    }
}
