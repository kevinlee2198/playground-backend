package com.wilton.playground.league.ical.service.dto;

import java.util.List;

/** A calendar feed, ready to serialize. */
public record IcalCalendar(String name, String timezone, List<IcalEvent> events) {

    private static final IcalCalendar EMPTY = new IcalCalendar("Playground", "UTC", List.of());

    /**
     * The one response for every feed the caller gets nothing from — unknown slug, missing or unknown
     * token, or access denied. Identical in every case, so it reveals neither whether a private slug
     * exists nor its name, and a revoked subscription clears itself instead of keeping stale events.
     */
    public static IcalCalendar empty() {
        return EMPTY;
    }
}
