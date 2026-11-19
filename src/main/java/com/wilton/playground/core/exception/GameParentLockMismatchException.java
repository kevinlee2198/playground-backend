package com.wilton.playground.core.exception;

/**
 * The locked game is not the one its parent lock was taken for: it was inserted, or its parent changed, between the
 * unlocked pre-read and the game load. Caught nowhere, so the transaction rolls back with nothing written.
 */
public class GameParentLockMismatchException extends RuntimeException {

    public GameParentLockMismatchException(Long gameId) {
        super("Game " + gameId + " is not in the parent lock taken for it");
    }
}
