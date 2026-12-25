package com.wilton.playground.core.controller.dto;

import com.wilton.playground.core.controller.dto.sport.baseball.CreateBaseballGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.basketball.CreateBasketballGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.football.CreateFootballGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.pickleball.CreatePickleballGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.tennis.CreateTennisGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.volleyball.CreateVolleyballGameInputGraphQLDto;
import jakarta.validation.Valid;

public record CreateGameInputGraphQLDto(
        @Valid CreateBaseballGameInputGraphQLDto baseball,
        @Valid CreateBasketballGameInputGraphQLDto basketball,
        @Valid CreateFootballGameInputGraphQLDto football,
        @Valid CreateTennisGameInputGraphQLDto tennis,
        @Valid CreatePickleballGameInputGraphQLDto pickleball,
        @Valid CreateVolleyballGameInputGraphQLDto volleyball) {}
