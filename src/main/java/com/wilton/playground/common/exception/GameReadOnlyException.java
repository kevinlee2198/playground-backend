package com.wilton.playground.common.exception;

public class GameReadOnlyException extends RefusedException {

    public GameReadOnlyException() {
        super("This game is read-only: its league or group is archived");
    }
}
