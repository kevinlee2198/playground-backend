package com.wilton.playground.league.ical.service;

import com.wilton.playground.league.ical.service.dto.IcalCalendar;

/**
 * Calendar feeds for one league or group, ±90 days around now. The token (nullable) is a feed-scoped
 * token ({@code IcalFeedTokenCodec}) identifying the subscriber; a missing, malformed or rotated token,
 * or one scoped to another feed, reads as anonymous. Every case the caller gets nothing from returns
 * {@link IcalCalendar#empty()}.
 */
public interface IcalFeedService {

    IcalCalendar leagueFeed(String token, String orgSlug, String leagueSlug);

    IcalCalendar groupFeed(String token, String groupSlug);
}
