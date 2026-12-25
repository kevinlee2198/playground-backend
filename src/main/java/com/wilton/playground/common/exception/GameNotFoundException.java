package com.wilton.playground.common.exception;

public class GameNotFoundException extends RefusedException {

    public GameNotFoundException() {
        super("Game not found");
    }
}
