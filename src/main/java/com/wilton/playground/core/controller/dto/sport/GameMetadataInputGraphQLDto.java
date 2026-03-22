package com.wilton.playground.core.controller.dto.sport;

import com.wilton.playground.core.controller.dto.sport.baseball.BaseballGameMetadataInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.basketball.BasketballGameMetadataInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.football.FootballGameMetadataInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.pickleball.PickleballGameMetadataInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.tennis.TennisGameMetadataInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.volleyball.VolleyballGameMetadataInputGraphQLDto;

public record GameMetadataInputGraphQLDto(
        BaseballGameMetadataInputGraphQLDto baseball,
        BasketballGameMetadataInputGraphQLDto basketball,
        TennisGameMetadataInputGraphQLDto tennis,
        FootballGameMetadataInputGraphQLDto football,
        PickleballGameMetadataInputGraphQLDto pickleball,
        VolleyballGameMetadataInputGraphQLDto volleyball) {}
