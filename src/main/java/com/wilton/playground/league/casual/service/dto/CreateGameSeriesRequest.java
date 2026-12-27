package com.wilton.playground.league.casual.service.dto;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.league.casual.rrule.WeeklyRecurrence;
import com.wilton.playground.league.shared.service.dto.GameDefaults;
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
        SportType sportType,
        GameDefaults gameDefaults,
        Integer maxParticipants) {}
