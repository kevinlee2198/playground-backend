package com.wilton.playground.league.exception;

public class SlugUnavailableException extends RuntimeException {

    public SlugUnavailableException(String slug, String scope) {
        super("Slug '" + slug + "' is unavailable in " + scope);
    }
}
