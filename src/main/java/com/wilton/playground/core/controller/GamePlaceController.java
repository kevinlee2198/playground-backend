package com.wilton.playground.core.controller;

import com.wilton.playground.common.api.geo.dto.PlaceGraphQLDto;
import com.wilton.playground.common.domain.geo.PlaceDetails;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.service.GamePlaces;
import graphql.schema.DataFetchingEnvironment;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;
import org.dataloader.DataLoader;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.execution.BatchLoaderRegistry;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
class GamePlaceController {

    private static final String GAME_PLACES_LOADER = "gamePlaces";

    private final ConversionService conversionService;

    @Autowired
    GamePlaceController(
            GamePlaces gamePlaces, ConversionService conversionService, BatchLoaderRegistry batchLoaderRegistry) {
        this.conversionService = conversionService;
        batchLoaderRegistry
                .<GameGraphQLDto, PlaceDetails>forName(GAME_PLACES_LOADER)
                .registerMappedBatchLoader((games, environment) -> Mono.fromCallable(
                        () -> placesByGame(gamePlaces, games, SecurityUtil.principalIn(environment.getContext()))));
    }

    private static Map<GameGraphQLDto, PlaceDetails> placesByGame(
            GamePlaces gamePlaces, Set<GameGraphQLDto> games, PlaygroundPrincipal viewer) {
        Map<Long, PlaceDetails> placesById =
                gamePlaces.placesOf(games.stream().map(GameGraphQLDto::getId).collect(Collectors.toSet()), viewer);
        Map<GameGraphQLDto, PlaceDetails> placesByGame = new HashMap<>();
        games.forEach(game -> placesByGame.put(game, placesById.get(game.getId())));
        return placesByGame;
    }

    @SchemaMapping(typeName = "Game", field = "place")
    public CompletableFuture<PlaceGraphQLDto> place(GameGraphQLDto game, DataFetchingEnvironment environment) {
        return placeOf(game, environment)
                .thenApply(place -> place == null ? null : conversionService.convert(place, PlaceGraphQLDto.class));
    }

    @SchemaMapping(typeName = "Game", field = "court")
    public CompletableFuture<String> court(GameGraphQLDto game, DataFetchingEnvironment environment) {
        return placeOf(game, environment).thenApply(place -> place == null ? null : place.court());
    }

    private static CompletableFuture<PlaceDetails> placeOf(GameGraphQLDto game, DataFetchingEnvironment environment) {
        DataLoader<GameGraphQLDto, PlaceDetails> loader = environment.getDataLoader(GAME_PLACES_LOADER);
        return loader.load(game);
    }
}
