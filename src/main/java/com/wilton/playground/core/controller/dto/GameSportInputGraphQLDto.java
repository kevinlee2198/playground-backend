package com.wilton.playground.core.controller.dto;

import com.wilton.playground.core.service.dto.sport.BaseballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.BasketballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.FootballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.PickleballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.SoccerGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.TennisGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.VolleyballGameMetadataRequest;
import java.util.Objects;
import java.util.stream.Stream;

public record GameSportInputGraphQLDto(
        BaseballGameMetadataRequest baseball,
        BasketballGameMetadataRequest basketball,
        FootballGameMetadataRequest football,
        TennisGameMetadataRequest tennis,
        PickleballGameMetadataRequest pickleball,
        VolleyballGameMetadataRequest volleyball,
        SoccerGameMetadataRequest soccer) {

    public GameMetadataRequest metadata() {
        return Stream.<GameMetadataRequest>of(baseball, basketball, football, tennis, pickleball, volleyball, soccer)
                .filter(Objects::nonNull)
                .findFirst()
                .orElseThrow();
    }
}
