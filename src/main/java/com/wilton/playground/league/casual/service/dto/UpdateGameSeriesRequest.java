package com.wilton.playground.league.casual.service.dto;

import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import com.wilton.playground.league.casual.rrule.WeeklyRecurrence;
import java.time.LocalDateTime;
import org.locationtech.jts.geom.Point;
import org.springframework.graphql.data.ArgumentValue;

public record UpdateGameSeriesRequest(
        Long seriesId,
        Long expectedVersion,
        String name,
        ArgumentValue<WeeklyRecurrence> recurrence,
        LocalDateTime dtstart,
        Integer durationMinutes,
        String locationName,
        Point locationGeo,
        GameMetadataRequest gameDefaults,
        Integer maxParticipants) {}
