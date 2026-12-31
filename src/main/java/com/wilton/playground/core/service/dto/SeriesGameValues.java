package com.wilton.playground.core.service.dto;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.util.TimeZones;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

/** What a series gives each of its games. The places are null for no limit, the place where the series has none. */
public record SeriesGameValues(
        LocalTime startTime, Duration duration, Integer places, Place place, GameMetadataRequest settings) {

    public Instant startOn(LocalDate date, String timeZone) {
        return TimeZones.momentOf(date.atTime(startTime), timeZone);
    }
}
