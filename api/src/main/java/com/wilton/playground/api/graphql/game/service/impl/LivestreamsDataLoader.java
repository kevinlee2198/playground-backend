package com.wilton.playground.api.graphql.game.service.impl;

import com.netflix.graphql.dgs.DgsDataLoader;
import com.wilton.playground.api.graphql.game.dto.LivestreamGraphQLDto;
import com.wilton.playground.game.service.LivestreamService;
import org.dataloader.MappedBatchLoader;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.stream.Collectors;

/**
 * Loads livestreams by game ids
 */
@DgsDataLoader(name = "livestreams")
public class LivestreamsDataLoader implements MappedBatchLoader<Long, List<LivestreamGraphQLDto>> {
    private final LivestreamService livestreamService;
    private final ConversionService conversionService;

    @Autowired
    public LivestreamsDataLoader(LivestreamService livestreamService, ConversionService conversionService) {
        this.livestreamService = livestreamService;
        this.conversionService = conversionService;
    }

    @Override
    public CompletionStage<Map<Long, List<LivestreamGraphQLDto>>> load(Set<Long> set) {
        return CompletableFuture.supplyAsync(() -> getLivestreams(set));
    }

    private Map<Long, List<LivestreamGraphQLDto>> getLivestreams(Set<Long> set) {
        return livestreamService.getLivestreamsByGameIds(set)
                .entrySet()
                .stream()
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        entry -> entry.getValue()
                                .stream()
                                .map(livestream -> conversionService.convert(livestream, LivestreamGraphQLDto.class))
                                .toList()
                ));
    }
}
