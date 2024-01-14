package com.wilton.playground.api.game.service.impl;

import com.wilton.playground.api.game.controller.dto.GameDto;
import com.wilton.playground.api.game.controller.dto.LivestreamDto;
import com.wilton.playground.api.game.controller.dto.TeamInstanceDto;
import com.wilton.playground.api.game.service.GameApiConversionService;
import com.wilton.playground.domain.game.Game;
import com.wilton.playground.domain.game.Livestream;
import com.wilton.playground.game.service.dto.GameSaveRequest;
import com.wilton.playground.game.statistic.service.dto.GameScore;
import org.apache.commons.collections4.CollectionUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class GameApiConversionServiceImpl implements GameApiConversionService {
    private final ConversionService conversionService;

    @Autowired
    public GameApiConversionServiceImpl(ConversionService conversionService) {
        this.conversionService = conversionService;
    }

    @Override
    public GameSaveRequest convert(GameDto.Request.Save saveRequest) {
        return conversionService.convert(saveRequest, GameSaveRequest.class);
    }

    @Override
    public GameDto.Response.Full convert(Game game, GameScore score, Collection<Livestream> livestreams) {
        return new GameDto.Response.Full(
                game.getId(),
                game.getStartDate(),
                game.getEndDate(),
                game.getSportType(),
                game.getGameState(),
                game.getTeamInstances()
                        .stream()
                        .map(teamInstance -> conversionService.convert(teamInstance, TeamInstanceDto.Response.Full.class))
                        .collect(Collectors.toSet()),
                convert(score),
                CollectionUtils.emptyIfNull(livestreams).stream()
                        .map(livestream -> conversionService.convert(livestream, LivestreamDto.Response.Full.class))
                        .collect(Collectors.toSet())
        );
    }

    private Set<GameDto.Response.TeamScore> convert(GameScore gameScore) {
        return gameScore == null ?
                Collections.emptySet() :
                gameScore.teamScores()
                        .stream()
                        .map(teamScore -> conversionService.convert(teamScore, GameDto.Response.TeamScore.class))
                        .collect(Collectors.toSet());
    }

    @Override
    public Page<GameDto.Response.Full> convert(Page<Game> games, Collection<GameScore> scores, Collection<Livestream> livestreams) {
        Map<Long, GameScore> gameIdToScore = scores.stream()
                .collect(Collectors.toMap(
                        GameScore::gameId,
                        Function.identity()
                ));
        Map<Long, List<Livestream>> gameIdToLivestream = livestreams.stream()
                .collect(Collectors.groupingBy(livestream -> livestream.getGame().getId()));
        return games.map(game -> convert(game, gameIdToScore.get(game.getId()), gameIdToLivestream.get(game.getId())));
    }
}
