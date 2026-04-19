package com.wilton.playground.league.exception;

public class SeasonNotFoundException extends RuntimeException {

    public SeasonNotFoundException(Long id) {
        super("Season " + id + " not found");
    }
}
