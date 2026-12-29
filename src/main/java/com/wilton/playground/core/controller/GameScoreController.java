package com.wilton.playground.core.controller;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.ScoreKind;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.controller.dto.GameSideGraphQLDto;
import com.wilton.playground.core.controller.dto.IndividualParticipantGraphQLDto;
import com.wilton.playground.core.controller.dto.SaveGameScoreInputGraphQLDto;
import com.wilton.playground.core.controller.dto.SaveGameScoreResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.SideScoreGraphQLDto;
import com.wilton.playground.core.controller.dto.TeamInstanceGraphQLDto;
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
import java.util.function.Function;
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
        return scoresOf(sides, GameSideGraphQLDto::sportType, GameSideGraphQLDto::id);
    }

    @BatchMapping(typeName = "TeamInstance", field = "score")
    public Map<TeamInstanceGraphQLDto, SideScoreGraphQLDto> teamScore(List<TeamInstanceGraphQLDto> teams) {
        return scoresOf(teams, TeamInstanceGraphQLDto::getSportType, TeamInstanceGraphQLDto::getId);
    }

    @BatchMapping(typeName = "IndividualParticipant", field = "score")
    public Map<IndividualParticipantGraphQLDto, SideScoreGraphQLDto> playerScore(
            List<IndividualParticipantGraphQLDto> players) {
        return scoresOf(players, IndividualParticipantGraphQLDto::getSportType, IndividualParticipantGraphQLDto::getId);
    }

    private <T> Map<T, SideScoreGraphQLDto> scoresOf(
            List<T> sides, Function<T, SportType> sportType, Function<T, Long> id) {
        Map<ScoreKind, List<T>> sidesByKind = sides.stream()
                .collect(Collectors.groupingBy(side -> sportType.apply(side).scoreKind()));
        Map<T, SideScoreGraphQLDto> result = new HashMap<>();
        sidesByKind.forEach((kind, sidesOfKind) -> {
            Map<Long, SideScore> scores =
                    gameScoreService.scoresOf(kind, sidesOfKind.stream().map(id).toList());
            sidesOfKind.forEach(side -> result.put(side, dtoOf(scores.get(id.apply(side)))));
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
