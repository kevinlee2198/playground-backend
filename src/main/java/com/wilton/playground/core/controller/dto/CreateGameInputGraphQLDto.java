package com.wilton.playground.core.controller.dto;

import com.wilton.playground.core.controller.dto.sport.baseball.CreateBaseballGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.basketball.CreateBasketballGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.football.CreateFootballGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.pickleball.CreatePickleballGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.tennis.CreateTennisGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.volleyball.CreateVolleyballGameInputGraphQLDto;

public record CreateGameInputGraphQLDto(
        CreateBaseballGameInputGraphQLDto baseball,
        CreateBasketballGameInputGraphQLDto basketball,
        CreateFootballGameInputGraphQLDto football,
        CreateTennisGameInputGraphQLDto tennis,
        CreatePickleballGameInputGraphQLDto pickleball,
        CreateVolleyballGameInputGraphQLDto volleyball) {}
