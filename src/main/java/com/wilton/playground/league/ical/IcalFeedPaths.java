package com.wilton.playground.league.ical;

/** Request paths of the calendar feed endpoints, shared by the controller and the URL builder. */
public final class IcalFeedPaths {

    public static final String LEAGUE = "/ical/league/{orgSlug}/{leagueSlug}.ics";
    public static final String GROUP = "/ical/group/{groupSlug}.ics";

    private IcalFeedPaths() {}
}
