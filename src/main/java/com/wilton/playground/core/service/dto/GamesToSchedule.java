package com.wilton.playground.core.service.dto;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import com.wilton.playground.user.domain.Person;
import java.time.LocalDateTime;
import java.util.List;

/**
 * @param timeZone the zone of the starts when the place has no point
 * @param place where all of them are played; null for games without a place, which then have no court either
 */
public record GamesToSchedule(
        Long seasonId,
        Long organizerId,
        GameMetadataRequest metadata,
        String timeZone,
        Place place,
        List<GameToSchedule> games) {

    public record GameToSchedule(LocalDateTime localStart, String court, LineUp home, LineUp away) {}

    public record LineUp(Long leagueTeamId, List<Person> persons) {}
}
