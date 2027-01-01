package com.wilton.playground.league.competition.controller.dto;

import com.wilton.playground.common.api.geo.converter.PlaceInputs;
import com.wilton.playground.common.api.geo.dto.PlaceInputGraphQLDto;
import com.wilton.playground.league.competition.service.dto.PublishScheduleRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import java.util.List;

public record PublishScheduleInputGraphQLDto(
        Long seasonId,
        Long divisionId,
        @Valid PlaceInputGraphQLDto place,
        @Valid List<ScheduledGameInputGraphQLDto> games) {

    public record ScheduledGameInputGraphQLDto(
            Long homeTeamId,
            Long awayTeamId,
            LocalDateTime localStart,
            @Size(max = 50) String court) {}

    public PublishScheduleRequest toRequest() {
        return new PublishScheduleRequest(
                seasonId,
                divisionId,
                place == null ? null : PlaceInputs.toPlace(place),
                games.stream()
                        .map(game -> new PublishScheduleRequest.Row(
                                game.homeTeamId(),
                                game.awayTeamId(),
                                game.localStart(),
                                PlaceInputs.toCourt(game.court())))
                        .toList());
    }

    public String mapPlaceId() {
        return place == null ? null : place.mapPlaceId();
    }
}
