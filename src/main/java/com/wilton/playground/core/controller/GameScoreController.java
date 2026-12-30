package com.wilton.playground.core.controller;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.ScoreKind;
import com.wilton.playground.core.controller.dto.GameSideGraphQLDto;
import com.wilton.playground.core.controller.dto.SaveGameScoreInputGraphQLDto;
import com.wilton.playground.core.controller.dto.SaveGameScoreResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.SideScoreGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.score.PointsScore;
import com.wilton.playground.core.domain.score.SetsScore;
import com.wilton.playground.core.domain.score.SideScore;
import com.wilton.playground.core.domain.score.TennisScore;
import com.wilton.playground.core.service.GameScoreService;
import com.wilton.playground.core.service.dto.SaveGameScoreRequest;
import jakarta.validation.Valid;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
class GameScoreController {
    private final GameScoreService gameScoreService;
    private final ConversionService conversionService;
    private final GameGraphQLDtoFactory gameGraphQLDtoFactory;

    @Autowired
    GameScoreController(
            GameScoreService gameScoreService,
            ConversionService conversionService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory) {
        this.gameScoreService = gameScoreService;
        this.conversionService = conversionService;
        this.gameGraphQLDtoFactory = gameGraphQLDtoFactory;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object saveGameScore(
            @Argument @Valid SaveGameScoreInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Game game =
                gameScoreService.saveGameScore(conversionService.convert(input, SaveGameScoreRequest.class), principal);
        return new SaveGameScoreResponseGraphQLDto(gameGraphQLDtoFactory.create(game));
    }

    @BatchMapping(typeName = "GameSide", field = "score")
    public Map<GameSideGraphQLDto, SideScoreGraphQLDto> sideScore(List<GameSideGraphQLDto> sides) {
        Map<ScoreKind, List<GameSideGraphQLDto>> sidesByKind = sides.stream()
                .collect(Collectors.groupingBy(side -> side.sportType().scoreKind()));
        Map<GameSideGraphQLDto, SideScoreGraphQLDto> result = new HashMap<>();
        sidesByKind.forEach((kind, sidesOfKind) -> {
            Map<Long, SideScore> scores = gameScoreService.scoresOf(
                    kind, sidesOfKind.stream().map(GameSideGraphQLDto::id).toList());
            sidesOfKind.forEach(side -> result.put(side, dtoOf(scores.get(side.id()))));
        });
        return result;
    }

    private static SideScoreGraphQLDto dtoOf(SideScore score) {
        return switch (score) {
            case null -> null;
            case PointsScore points -> new SideScoreGraphQLDto.Points(points.total());
            case SetsScore sets -> new SideScoreGraphQLDto.Sets(sets.total(), sets.getSets());
            case TennisScore tennis -> new SideScoreGraphQLDto.Tennis(tennis.total(), tennis.getSets());
        };
    }
}
