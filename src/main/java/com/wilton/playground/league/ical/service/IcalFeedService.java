package com.wilton.playground.league.ical.service;

import com.wilton.playground.league.ical.service.dto.IcalCalendar;

public interface IcalFeedService {

    IcalCalendar leagueFeed(String token, String orgSlug, String leagueSlug);

    IcalCalendar groupFeed(String token, String groupSlug);
}
