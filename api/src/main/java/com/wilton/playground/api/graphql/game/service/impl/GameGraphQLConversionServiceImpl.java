package com.wilton.playground.api.graphql.game.service.impl;

import com.wilton.playground.api.graphql.game.dto.GameGraphQLDto;
import com.wilton.playground.api.graphql.game.dto.LivestreamGraphQLDto;
import com.wilton.playground.api.graphql.game.dto.SaveGameInput;
import com.wilton.playground.api.graphql.game.dto.SaveGameResponse;
import com.wilton.playground.api.graphql.game.dto.TeamInstanceGraphQLDto;
import com.wilton.playground.api.graphql.game.service.GameGraphQLConversionService;
import com.wilton.playground.domain.game.Game;
import com.wilton.playground.game.service.dto.GameSaveRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.stereotype.Service;

import java.util.stream.Collectors;

@Service
public class GameGraphQLConversionServiceImpl implements GameGraphQLConversionService {
    private final ConversionService conversionService;

    @Autowired
    public GameGraphQLConversionServiceImpl(ConversionService conversionService) {
        this.conversionService = conversionService;
    }

    @Override
    public GameSaveRequest convert(SaveGameInput saveGameInput) {
        return conversionService.convert(saveGameInput, GameSaveRequest.class);
    }

    @Override
    public GameGraphQLDto convert(Game game) {
        return new GameGraphQLDto(
                game.getId(),
                game.getStartDate(),
                game.getEndDate(),
                game.getSportType(),
                game.getGameState(),
                game.getTeamInstances()
                        .stream()
                        .map(teamInstance -> conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class))
                        .collect(Collectors.toList()),
                game.getLivestreams().stream()
                        .map(livestream -> conversionService.convert(livestream, LivestreamGraphQLDto.class))
                        .collect(Collectors.toList())
        );
    }

    @Override
    public SaveGameResponse convertToSaveGameResponse(Game game) {
        return conversionService.convert(game, SaveGameResponse.class);
    }
}
