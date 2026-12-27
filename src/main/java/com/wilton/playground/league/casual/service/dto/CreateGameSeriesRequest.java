package com.wilton.playground.league.casual.service.dto;

import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import com.wilton.playground.league.casual.rrule.WeeklyRecurrence;
import java.time.LocalDateTime;
import org.locationtech.jts.geom.Point;

public record CreateGameSeriesRequest(
        Long groupId,
        String name,
        WeeklyRecurrence recurrence,
        LocalDateTime dtstart,
        Integer durationMinutes,
        String locationName,
        Point locationGeo,
        GameMetadataRequest gameDefaults,
        Integer maxParticipants) {}
