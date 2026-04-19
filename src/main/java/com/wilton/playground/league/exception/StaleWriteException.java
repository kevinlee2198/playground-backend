package com.wilton.playground.league.exception;

public class StaleWriteException extends RuntimeException {

    public StaleWriteException(String entityName, Long id) {
        super(entityName + " " + id + " was modified concurrently");
    }
}
