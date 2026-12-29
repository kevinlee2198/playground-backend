package com.wilton.playground.league.ical.service;

import com.wilton.playground.league.ical.service.dto.IcalCalendar;

public interface IcalFeedService {

    IcalCalendar leagueFeed(String token, Long leagueId);

    IcalCalendar groupFeed(String token, Long groupId);
}
