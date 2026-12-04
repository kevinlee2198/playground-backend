package com.wilton.playground.league.ical.controller.dto;

public record CalendarFeedGraphQLDto(String url, boolean isPersonal) {

    @Override
    public String toString() {
        return "CalendarFeedGraphQLDto[isPersonal=" + isPersonal + "]";
    }
}
