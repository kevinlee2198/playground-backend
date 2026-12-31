package com.wilton.playground.league.casual.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.repository.GameSeriesRepository;
import com.wilton.playground.league.casual.service.GameSeriesAction;
import com.wilton.playground.league.casual.service.GameSeriesActions;
import com.wilton.playground.league.casual.service.dto.GameSeriesQuestion;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class GameSeriesActionsImpl implements GameSeriesActions {

    private final GameSeriesRepository gameSeriesRepository;
    private final SeriesTimeZones seriesTimeZones;
    private final OwnerArchiveGate ownerArchiveGate;
    private final LeaguePermissionContext permissionContext;

    @Autowired
    GameSeriesActionsImpl(
            GameSeriesRepository gameSeriesRepository,
            SeriesTimeZones seriesTimeZones,
            OwnerArchiveGate ownerArchiveGate,
            LeaguePermissionContext permissionContext) {
        this.gameSeriesRepository = gameSeriesRepository;
        this.seriesTimeZones = seriesTimeZones;
        this.ownerArchiveGate = ownerArchiveGate;
        this.permissionContext = permissionContext;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<GameSeriesQuestion, Boolean> can(Set<GameSeriesQuestion> questions, PlaygroundPrincipal principal) {
        List<GameSeries> found = gameSeriesRepository.findAllById(
                questions.stream().map(GameSeriesQuestion::seriesId).collect(Collectors.toSet()));
        Set<Long> archivedGroupIds = ownerArchiveGate.archivedIds(
                found.stream().map(GameSeries::getGroupId).collect(Collectors.toSet()));
        Instant now = Instant.now();
        Map<Long, GameSeries> running = found.stream()
                .filter(series -> !archivedGroupIds.contains(series.getGroupId()))
                .filter(series -> !seriesTimeZones.hasEnded(series, now))
                .collect(Collectors.toMap(GameSeries::getId, Function.identity()));
        Map<Long, PermissionActionsOnResource> requestByGroupId = new HashMap<>();
        for (GameSeries series : running.values()) {
            requestByGroupId.computeIfAbsent(
                    series.getGroupId(),
                    groupId -> new PermissionActionsOnResource(
                            GameSeriesServiceImpl.resource(groupId, null),
                            PlaygroundResourceAction.UPDATE,
                            PlaygroundResourceAction.ALWAYS_IN));
        }
        Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> answers = requestByGroupId.isEmpty()
                ? Map.of()
                : permissionContext.isAllowedMany(principal, List.copyOf(requestByGroupId.values()));

        Map<GameSeriesQuestion, Boolean> result = new HashMap<>();
        for (GameSeriesQuestion question : questions) {
            GameSeries series = running.get(question.seriesId());
            result.put(
                    question,
                    series != null
                            && answers.getOrDefault(
                                            requestByGroupId
                                                    .get(series.getGroupId())
                                                    .getResource(),
                                            Map.of())
                                    .getOrDefault(policyActionOf(question.action()), false));
        }
        return result;
    }

    private static PlaygroundResourceAction policyActionOf(GameSeriesAction action) {
        return switch (action) {
            case UPDATE -> PlaygroundResourceAction.UPDATE;
            case ALWAYS_IN -> PlaygroundResourceAction.ALWAYS_IN;
        };
    }
}
