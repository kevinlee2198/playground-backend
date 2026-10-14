package com.wilton.playground.league.casual.service.dto;

import com.wilton.playground.league.shared.service.dto.GameDefaults;
import java.time.Instant;
import org.locationtech.jts.geom.Point;

/** Partial update: null fields are left unchanged. {@code sportType} is immutable after create. */
public record UpdateGameSeriesRequest(
        Long seriesId,
        Long expectedVersion,
        String name,
        String rrule,
        Instant dtstart,
        Integer durationMinutes,
        String locationName,
        Point locationGeo,
        GameDefaults gameDefaults,
        Integer maxParticipants) {}
