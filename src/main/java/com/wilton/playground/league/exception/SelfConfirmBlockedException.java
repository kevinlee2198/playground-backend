package com.wilton.playground.league.exception;

public class SelfConfirmBlockedException extends RuntimeException {

    public SelfConfirmBlockedException(Long gameId, Long userId) {
        super("User " + userId + " cannot confirm their own reported result for Game " + gameId);
    }
}
