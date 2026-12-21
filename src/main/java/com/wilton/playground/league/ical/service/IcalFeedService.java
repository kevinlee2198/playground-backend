package com.wilton.playground.league.ical.service;

import com.wilton.playground.league.ical.service.dto.IcalCalendar;
import org.jspecify.annotations.Nullable;

public interface IcalFeedService {

    IcalCalendar leagueFeed(@Nullable String token, String orgSlug, String leagueSlug);

    IcalCalendar groupFeed(@Nullable String token, String groupSlug);
}
