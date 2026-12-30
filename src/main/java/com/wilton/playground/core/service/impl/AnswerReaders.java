package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.repository.SideIdRow;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
class AnswerReaders {

    record ReadableAnswers(Set<Long> wholeGameIds, Map<Long, Set<Long>> ownSideIdsByGameId) {

        boolean includes(Long gameId, Long sideId) {
            return wholeGameIds.contains(gameId)
                    || sideId != null && ownSidesOf(gameId).contains(sideId);
        }

        Set<Long> ownSidesOf(Long gameId) {
            return ownSideIdsByGameId.getOrDefault(gameId, Set.of());
        }
    }

    private final GameAccessSql gameAccessSql;
    private final GameSideRepository gameSideRepository;
    private final GamePermissionPrincipals gamePermissionPrincipals;
    private final PermissionService permissionService;

    @Autowired
    AnswerReaders(
            GameAccessSql gameAccessSql,
            GameSideRepository gameSideRepository,
            GamePermissionPrincipals gamePermissionPrincipals,
            PermissionService permissionService) {
        this.gameAccessSql = gameAccessSql;
        this.gameSideRepository = gameSideRepository;
        this.gamePermissionPrincipals = gamePermissionPrincipals;
        this.permissionService = permissionService;
    }

    ReadableAnswers readableBy(PlaygroundPrincipal viewer, Set<Long> gameIds, Set<Long> gameIdsWithTeams) {
        if (viewer == null || gameIds.isEmpty()) {
            return new ReadableAnswers(Set.of(), Map.of());
        }
        Set<Long> wholeGameIds = gameAccessSql.findAnswersReadable(gameIds, viewer);
        Set<Long> others = new HashSet<>(gameIdsWithTeams);
        others.removeAll(wholeGameIds);
        return new ReadableAnswers(wholeGameIds, others.isEmpty() ? Map.of() : ownSides(others, viewer));
    }

    private Map<Long, Set<Long>> ownSides(Set<Long> gameIds, PlaygroundPrincipal viewer) {
        List<SideIdRow> sides = gameSideRepository.findIdRowsByGameIdIn(gameIds).stream()
                .filter(side -> side.leagueTeamId() != null)
                .toList();
        if (sides.isEmpty()) {
            return Map.of();
        }
        Map<Long, PermissionResource> sideByTeamId = sides.stream()
                .map(SideIdRow::leagueTeamId)
                .distinct()
                .collect(Collectors.toMap(teamId -> teamId, AnswerReaders::sideOf));
        Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> allowed = permissionService.hasPermission(
                gamePermissionPrincipals.buildWithLeagueTeams(viewer),
                sideByTeamId.values().stream()
                        .map(side -> new PermissionActionsOnResource(side, PlaygroundResourceAction.READ_ANSWERS))
                        .toList());
        return sides.stream()
                .filter(side ->
                        Boolean.TRUE.equals(allowed.getOrDefault(sideByTeamId.get(side.leagueTeamId()), Map.of())
                                .get(PlaygroundResourceAction.READ_ANSWERS)))
                .collect(Collectors.groupingBy(
                        SideIdRow::gameId, Collectors.mapping(SideIdRow::sideId, Collectors.toSet())));
    }

    private static PermissionResource sideOf(Long leagueTeamId) {
        return PermissionResource.builder()
                .kind(RosterResources.GAME_SIDE)
                .attributes(ResourceAttributeEnrichers.withSideLeagueTeam(Map::of, leagueTeamId)
                        .enrich())
                .build();
    }
}
