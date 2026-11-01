package com.wilton.playground.league.ical.controller.dto;

/** {@code CalendarFeed}: a feed URL computed for the viewer on every request, never stored. */
public record CalendarFeedGraphQLDto(String url, boolean isPersonal) {

    // A personal url is a bearer credential: keep it out of anything that logs this record.
    @Override
    public String toString() {
        return "CalendarFeedGraphQLDto[isPersonal=" + isPersonal + "]";
    }
}
