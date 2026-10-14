package com.wilton.playground.league.casual.controller;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.GameSeriesGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.GameSeriesOccurrenceGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.GroupGraphQLDto;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.service.GameSeriesService;
import com.wilton.playground.league.casual.service.GroupService;
import com.wilton.playground.league.casual.service.dto.GameSeriesOccurrence;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.web.bind.annotation.RestController;

/**
 * Casual-group fields on the core {@code Game} type. Unlike {@code GameContextLeagueContributor},
 * every field is filtered per row by a live member {@code read} check (deduped per group): a game
 * can be reachable by people who are not group members (e.g. its participants), and groups and
 * series are member-only. Do not "simplify" this toward the league contributor.
 */
@RestController
public class GameContextGroupContributor {

    private final GroupService groupService;
    private final GameSeriesService gameSeriesService;
    private final ConversionService conversionService;

    @Autowired
    public GameContextGroupContributor(
            GroupService groupService, GameSeriesService gameSeriesService, ConversionService conversionService) {
        this.groupService = groupService;
        this.gameSeriesService = gameSeriesService;
        this.conversionService = conversionService;
    }

    @BatchMapping(typeName = "Game", field = "group")
    public Map<GameGraphQLDto, GroupGraphQLDto> gameGroup(
            List<GameGraphQLDto> games, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<Long> groupIds = games.stream()
                .map(GameGraphQLDto::getGroupId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, Group> readable =
                groupIds.isEmpty() ? Map.of() : groupService.findReadableByIds(groupIds, effective(principal));

        Map<GameGraphQLDto, GroupGraphQLDto> result = new HashMap<>();
        for (GameGraphQLDto game : games) {
            Group group = game.getGroupId() == null ? null : readable.get(game.getGroupId());
            result.put(game, group == null ? null : conversionService.convert(group, GroupGraphQLDto.class));
        }
        return result;
    }

    @BatchMapping(typeName = "Game", field = "sourceSeries")
    public Map<GameGraphQLDto, GameSeriesGraphQLDto> gameSourceSeries(
            List<GameGraphQLDto> games, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Map<Long, GameSeries> readable = readableSeries(games, principal);
        Map<GameGraphQLDto, GameSeriesGraphQLDto> result = new HashMap<>();
        for (GameGraphQLDto game : games) {
            GameSeries series = game.getSourceSeriesId() == null ? null : readable.get(game.getSourceSeriesId());
            result.put(game, series == null ? null : conversionService.convert(series, GameSeriesGraphQLDto.class));
        }
        return result;
    }

    /** The occurrence's {@code materializedGame} is the game itself. */
    @BatchMapping(typeName = "Game", field = "sourceOccurrence")
    public Map<GameGraphQLDto, GameSeriesOccurrenceGraphQLDto> gameSourceOccurrence(
            List<GameGraphQLDto> games, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Map<Long, GameSeries> readable = readableSeries(games, principal);
        Map<GameGraphQLDto, GameSeriesOccurrenceGraphQLDto> result = new HashMap<>();
        for (GameGraphQLDto game : games) {
            GameSeries series = game.getSourceSeriesId() == null ? null : readable.get(game.getSourceSeriesId());
            if (series == null) {
                result.put(game, null);
                continue;
            }
            GameSeriesOccurrence occurrence =
                    gameSeriesService.occurrenceOf(series, game.getSourceOccurrenceDate(), null);
            result.put(
                    game,
                    new GameSeriesOccurrenceGraphQLDto(
                            conversionService.convert(series, GameSeriesGraphQLDto.class),
                            occurrence.localOccurrenceDate(),
                            occurrence.startInstant(),
                            occurrence.skipped(),
                            game));
        }
        return result;
    }

    private Map<Long, GameSeries> readableSeries(List<GameGraphQLDto> games, PlaygroundPrincipal principal) {
        Set<Long> seriesIds = games.stream()
                .map(GameGraphQLDto::getSourceSeriesId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        return seriesIds.isEmpty() ? Map.of() : gameSeriesService.findReadableByIds(seriesIds, effective(principal));
    }

    private static PlaygroundPrincipal effective(PlaygroundPrincipal principal) {
        return principal != null ? principal : SecurityUtil.getAnonymousUser();
    }
}
