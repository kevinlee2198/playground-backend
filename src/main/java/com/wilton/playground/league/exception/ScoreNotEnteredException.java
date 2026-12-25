package com.wilton.playground.league.exception;

public class ScoreNotEnteredException extends RuntimeException {

    public ScoreNotEnteredException() {
        super("The game has no score, or it is a tie");
    }
}
