package com.wilton.playground.league.exception;

public class SlugUnavailableException extends RuntimeException {

    private final String slug;

    public SlugUnavailableException(String slug, String scope) {
        super("Slug '" + slug + "' is unavailable in " + scope);
        this.slug = slug;
    }

    public String getSlug() {
        return slug;
    }
}
