package com.wilton.playground.api.graphql.game.service.impl;

import com.netflix.graphql.dgs.DgsDataLoader;
import com.wilton.playground.api.graphql.game.dto.TeamInstanceGraphQLDto;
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
 * Loads team instances by game ids
 */
@DgsDataLoader(name = "teamInstances")
public class TeamInstancesDataLoader implements MappedBatchLoader<Long, List<TeamInstanceGraphQLDto>> {
    private final TeamInstanceService teamInstanceService;
    private final ConversionService conversionService;

    @Autowired
    public TeamInstancesDataLoader(TeamInstanceService teamInstanceService, ConversionService conversionService) {
        this.teamInstanceService = teamInstanceService;
        this.conversionService = conversionService;
    }

    @Override
    public CompletionStage<Map<Long, List<TeamInstanceGraphQLDto>>> load(Set<Long> set) {
        return CompletableFuture.supplyAsync(() -> getTeamInstances(set));
    }

    private Map<Long, List<TeamInstanceGraphQLDto>> getTeamInstances(Set<Long> set) {
        return teamInstanceService.getTeamInstancesByGameIds(set)
                .entrySet()
                .stream()
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        entry -> entry.getValue()
                                .stream()
                                .map(teamInstance -> conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class))
                                .toList()
                ));
    }
}
