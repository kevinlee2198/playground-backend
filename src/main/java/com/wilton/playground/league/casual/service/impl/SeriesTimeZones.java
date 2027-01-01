package com.wilton.playground.league.casual.service.impl;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.util.TimeZones;
import com.wilton.playground.core.service.PlaceTimeZones;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.exception.GroupNotFoundException;
import java.time.Instant;
import java.time.LocalDate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
class SeriesTimeZones {

    private final GroupRepository groupRepository;
    private final PlaceTimeZones placeTimeZones;

    @Autowired
    SeriesTimeZones(GroupRepository groupRepository, PlaceTimeZones placeTimeZones) {
        this.groupRepository = groupRepository;
        this.placeTimeZones = placeTimeZones;
    }

    void setPlace(GameSeries series, Place place) {
        series.setPlace(place);
        series.setTimeZone(placeTimeZones.zoneOf(place).orElse(null));
    }

    boolean hasEnded(GameSeries series, Instant now) {
        return series.getLastDay() != null && series.getLastDay().isBefore(todayAt(series, now));
    }

    LocalDate todayAt(GameSeries series, Instant now) {
        return TimeZones.clockTimeOf(now, zoneOf(series)).toLocalDate();
    }

    String zoneOf(GameSeries series) {
        if (series.getTimeZone() != null) {
            return series.getTimeZone();
        }
        return groupRepository
                .findById(series.getGroupId())
                .orElseThrow(() -> new GroupNotFoundException(series.getGroupId()))
                .getTimezone();
    }
}
