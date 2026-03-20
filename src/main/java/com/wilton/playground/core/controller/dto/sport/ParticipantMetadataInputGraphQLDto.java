package com.wilton.playground.core.controller.dto.sport;

import com.wilton.playground.core.controller.dto.sport.baseball.BaseballParticipantMetadataInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.basketball.BasketballParticipantMetadataInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.football.FootballParticipantMetadataInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.pickleball.PickleballParticipantMetadataInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.tennis.TennisParticipantMetadataInputGraphQLDto;

public record ParticipantMetadataInputGraphQLDto(
        BaseballParticipantMetadataInputGraphQLDto baseball,
        BasketballParticipantMetadataInputGraphQLDto basketball,
        TennisParticipantMetadataInputGraphQLDto tennis,
        FootballParticipantMetadataInputGraphQLDto football,
        PickleballParticipantMetadataInputGraphQLDto pickleball) {}
