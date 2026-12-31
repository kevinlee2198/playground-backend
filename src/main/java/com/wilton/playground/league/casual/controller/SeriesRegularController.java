package com.wilton.playground.league.casual.controller;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.league.casual.controller.dto.GameSeriesGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.SetAlwaysInResponseGraphQLDto;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.service.GameSeriesAction;
import com.wilton.playground.league.casual.service.GameSeriesActions;
import com.wilton.playground.league.casual.service.SeriesRegulars;
import com.wilton.playground.league.casual.service.dto.GameSeriesQuestion;
import com.wilton.playground.league.shared.controller.dto.MemberGraphQLDto;
import com.wilton.playground.league.shared.domain.Membership;
import graphql.schema.DataFetchingEnvironment;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;
import org.dataloader.DataLoader;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.execution.BatchLoaderRegistry;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
class SeriesRegularController {

    private static final String SERIES_ACTIONS = "gameSeriesActions";

    private final SeriesRegulars seriesRegulars;
    private final ConversionService conversionService;

    @Autowired
    SeriesRegularController(
            SeriesRegulars seriesRegulars,
            GameSeriesActions gameSeriesActions,
            ConversionService conversionService,
            BatchLoaderRegistry batchLoaderRegistry) {
        this.seriesRegulars = seriesRegulars;
        this.conversionService = conversionService;
        batchLoaderRegistry
                .<GameSeriesQuestion, Boolean>forName(SERIES_ACTIONS)
                .registerMappedBatchLoader((questions, environment) -> Mono.fromCallable(
                        () -> gameSeriesActions.can(questions, SecurityUtil.principalIn(environment.getContext()))));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object setAlwaysIn(
            @Argument Long seriesId,
            @Argument boolean alwaysIn,
            @Argument Long memberId,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        GameSeries series = seriesRegulars.setAlwaysIn(seriesId, alwaysIn, memberId, principal);
        return new SetAlwaysInResponseGraphQLDto(conversionService.convert(series, GameSeriesGraphQLDto.class));
    }

    @SchemaMapping(typeName = "GameSeries", field = "can")
    public CompletableFuture<Boolean> can(
            GameSeriesGraphQLDto series, @Argument GameSeriesAction action, DataFetchingEnvironment environment) {
        DataLoader<GameSeriesQuestion, Boolean> loader = environment.getDataLoader(SERIES_ACTIONS);
        return loader.load(new GameSeriesQuestion(series.getId(), action));
    }

    @BatchMapping(typeName = "GameSeries", field = "viewerAlwaysIn")
    public Map<GameSeriesGraphQLDto, Boolean> viewerAlwaysIn(
            List<GameSeriesGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<Long> alwaysIn = seriesRegulars.findSeriesIdsOfRegular(idsOf(sources), principal);
        return sources.stream()
                .collect(Collectors.toMap(series -> series, series -> alwaysIn.contains(series.getId())));
    }

    @BatchMapping(typeName = "GameSeries", field = "regulars")
    public Map<GameSeriesGraphQLDto, List<MemberGraphQLDto>> regulars(
            List<GameSeriesGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Map<Long, List<Membership>> regulars = seriesRegulars.findRegulars(idsOf(sources), principal);
        Map<GameSeriesGraphQLDto, List<MemberGraphQLDto>> result = new HashMap<>();
        for (GameSeriesGraphQLDto series : sources) {
            result.put(
                    series,
                    regulars.getOrDefault(series.getId(), List.of()).stream()
                            .map(MemberGraphQLDto::of)
                            .toList());
        }
        return result;
    }

    private static Set<Long> idsOf(List<GameSeriesGraphQLDto> sources) {
        return sources.stream().map(GameSeriesGraphQLDto::getId).collect(Collectors.toSet());
    }
}
