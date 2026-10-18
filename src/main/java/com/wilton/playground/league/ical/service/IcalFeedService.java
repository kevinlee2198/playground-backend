package com.wilton.playground.league.ical.service;

import com.wilton.playground.league.ical.service.dto.IcalCalendar;

/**
 * Calendar feeds for one league or group, ±90 days around now. The token (nullable) identifies the
 * subscriber; a missing or unknown token reads as anonymous. Every case the caller gets nothing from
 * returns {@link IcalCalendar#empty()}.
 */
public interface IcalFeedService {

    IcalCalendar leagueFeed(String token, String orgSlug, String leagueSlug);

    IcalCalendar groupFeed(String token, String groupSlug);
}
