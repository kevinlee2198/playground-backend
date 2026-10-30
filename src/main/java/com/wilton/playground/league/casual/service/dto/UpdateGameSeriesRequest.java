package com.wilton.playground.league.casual.service.dto;

import com.wilton.playground.league.casual.rrule.WeeklyRecurrence;
import com.wilton.playground.league.shared.service.dto.GameDefaults;
import java.time.Instant;
import org.locationtech.jts.geom.Point;
import org.springframework.graphql.data.ArgumentValue;

/**
 * Partial update: null fields are left unchanged. {@code sportType} is immutable after create.
 * {@code recurrence} distinguishes omitted (unchanged) from an explicit null (rejected); a supplied
 * value replaces the whole rule.
 */
public record UpdateGameSeriesRequest(
        Long seriesId,
        Long expectedVersion,
        String name,
        ArgumentValue<WeeklyRecurrence> recurrence,
        Instant dtstart,
        Integer durationMinutes,
        String locationName,
        Point locationGeo,
        GameDefaults gameDefaults,
        Integer maxParticipants) {}
