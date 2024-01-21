package com.wilton.playground.api.graphql.game.service.impl;

import com.netflix.graphql.dgs.DgsDataLoader;
import com.wilton.playground.api.graphql.game.dto.PlayerGraphQLDto;
import com.wilton.playground.game.service.TeamInstanceService;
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
 * Loads player data by team instance ids
 */
@DgsDataLoader(name = "players")
public class PlayersDataLoader implements MappedBatchLoader<Long, List<PlayerGraphQLDto>> {
    private final TeamInstanceService teamInstanceService;
    private final ConversionService conversionService;

    @Autowired
    public PlayersDataLoader(TeamInstanceService teamInstanceService, ConversionService conversionService) {
        this.teamInstanceService = teamInstanceService;
        this.conversionService = conversionService;
    }

    @Override
    public CompletionStage<Map<Long, List<PlayerGraphQLDto>>> load(Set<Long> set) {
        return CompletableFuture.supplyAsync(() -> getPlayers(set));
    }

    private Map<Long, List<PlayerGraphQLDto>> getPlayers(Set<Long> set) {
        return teamInstanceService.getPlayersInTeamInstances(set)
                .entrySet()
                .stream()
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        entry -> entry.getValue()
                                .stream()
                                .map(player -> conversionService.convert(player, PlayerGraphQLDto.class))
                                .toList()
                ));
    }
}
