package com.wilton.playground.core.exception;

public class GameParentLockMismatchException extends RuntimeException {

    public GameParentLockMismatchException(Long gameId) {
        super("Game " + gameId + " is not in the parent lock taken for it");
    }
}
