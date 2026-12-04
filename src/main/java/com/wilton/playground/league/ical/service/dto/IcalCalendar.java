package com.wilton.playground.league.ical.service.dto;

import java.util.List;

public record IcalCalendar(String name, String timezone, List<IcalEvent> events) {

    private static final IcalCalendar EMPTY = new IcalCalendar("Playground", "UTC", List.of());

    public static IcalCalendar empty() {
        return EMPTY;
    }
}
