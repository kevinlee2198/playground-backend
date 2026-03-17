package com.wilton.playground.core.controller.dto;

import com.wilton.playground.core.controller.dto.sport.CreateBaseballGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.CreateBasketballGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.CreateFootballGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.CreatePickleballGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.CreateTennisGameInputGraphQLDto;

public record CreateGameInputGraphQLDto(
        CreateBaseballGameInputGraphQLDto baseball,
        CreateBasketballGameInputGraphQLDto basketball,
        CreateFootballGameInputGraphQLDto football,
        CreateTennisGameInputGraphQLDto tennis,
        CreatePickleballGameInputGraphQLDto pickleball) {}
