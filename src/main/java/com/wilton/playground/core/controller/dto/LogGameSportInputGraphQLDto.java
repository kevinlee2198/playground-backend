package com.wilton.playground.core.controller.dto;

import com.wilton.playground.core.controller.dto.sport.baseball.CreateBaseballGameMetadataInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.basketball.CreateBasketballGameMetadataInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.football.CreateFootballGameMetadataInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.pickleball.CreatePickleballGameMetadataInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.tennis.CreateTennisGameMetadataInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.volleyball.CreateVolleyballGameMetadataInputGraphQLDto;
import jakarta.validation.Valid;

public record LogGameSportInputGraphQLDto(
        @Valid CreateBaseballGameMetadataInputGraphQLDto baseball,
        @Valid CreateBasketballGameMetadataInputGraphQLDto basketball,
        @Valid CreateFootballGameMetadataInputGraphQLDto football,
        @Valid CreateTennisGameMetadataInputGraphQLDto tennis,
        @Valid CreatePickleballGameMetadataInputGraphQLDto pickleball,
        @Valid CreateVolleyballGameMetadataInputGraphQLDto volleyball) {}
