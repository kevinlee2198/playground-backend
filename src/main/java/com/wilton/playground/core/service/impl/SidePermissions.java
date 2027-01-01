package com.wilton.playground.core.service.impl;

import static com.wilton.playground.core.security.GameVisibilityAttributeMaps.GAME_RESOURCE_NAME;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.ResourceAttributeEnricher;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.repository.GameAthleteRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.GameAthleteUserIdResolver;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameOwnershipResolver.GameOwnership;
import com.wilton.playground.core.service.LockedGame;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

@Component
class SidePermissions {

    record GameAccess(GameAuthScope scope, GameOwnership ownership, List<Long> placeUserIds, boolean resultConfirmed) {}

    private final GameRepository gameRepository;
    private final GameAthleteRepository gameAthleteRepository;
    private final GameOwnershipResolver gameOwnershipResolver;
    private final GameAthleteUserIdResolver gameAthleteUserIdResolver;
    private final GamePermissionPrincipals gamePermissionPrincipals;
    private final PermissionService permissionService;

    @Autowired
    SidePermissions(
            GameRepository gameRepository,
            GameAthleteRepository gameAthleteRepository,
            GameOwnershipResolver gameOwnershipResolver,
            GameAthleteUserIdResolver gameAthleteUserIdResolver,
            GamePermissionPrincipals gamePermissionPrincipals,
            PermissionService permissionService) {
        this.gameRepository = gameRepository;
        this.gameAthleteRepository = gameAthleteRepository;
        this.gameOwnershipResolver = gameOwnershipResolver;
        this.gameAthleteUserIdResolver = gameAthleteUserIdResolver;
        this.gamePermissionPrincipals = gamePermissionPrincipals;
        this.permissionService = permissionService;
    }

    Optional<GameAccess> beforeTheLock(Long gameId) {
        return beforeTheLock(gameId, null);
    }

    Optional<GameAccess> beforeTheLock(Long gameId, String token) {
        return accessTo(gameId, token);
    }

    GameAccess behindTheLock(LockedGame locked) {
        return accessTo(locked.game().getId(), null).orElseThrow();
    }

    private Optional<GameAccess> accessTo(Long gameId, String token) {
        return gameRepository.findAuthRowsByIdIn(List.of(gameId)).stream()
                .findFirst()
                .map(row -> new GameAccess(
                        GameAuthScope.of(row, token),
                        gameOwnershipResolver.resolve(gameId),
                        List.copyOf(gameAthleteUserIdResolver.resolvePlaceUserIds(gameId)),
                        row.getResultConfirmed()));
    }

    void requireOrganizer(PlaygroundResourceAction action, GameAccess game, PlaygroundPrincipal principal) {
        requireOrganizerOrCaptain(action, game, null, principal);
    }

    boolean isOrganizer(PlaygroundResourceAction action, GameAccess game, PlaygroundPrincipal principal) {
        return allows(
                RosterResources.GAME_SIDE,
                action,
                side(game, List.of(), null),
                gamePermissionPrincipals.build(principal));
    }

    void requireOrganizerOrCaptain(
            PlaygroundResourceAction action, GameAccess game, Long leagueTeamId, PlaygroundPrincipal principal) {
        require(
                RosterResources.GAME_SIDE,
                action,
                RosterResources.sideOfLeagueTeam(
                        game.scope(), game.ownership(), game.placeUserIds(), game.resultConfirmed(), leagueTeamId),
                leagueTeamId == null
                        ? gamePermissionPrincipals.build(principal)
                        : gamePermissionPrincipals.buildWithLeagueTeams(principal));
    }

    void requireBringingAGuest(GameAccess game, PlaygroundPrincipal principal) {
        require(
                GAME_RESOURCE_NAME,
                PlaygroundResourceAction.BRING_GUEST,
                whoPlaysIn(game),
                gamePermissionPrincipals.build(principal));
    }

    void requireManagingSides(GameAccess game, PlaygroundPrincipal principal) {
        if (!managesSides(game, principal)) {
            throw new AccessDeniedException("User cannot manage the sides of the game");
        }
    }

    boolean managesSides(GameAccess game, PlaygroundPrincipal principal) {
        return allows(
                GAME_RESOURCE_NAME,
                PlaygroundResourceAction.MANAGE_SIDES,
                ResourceAttributeEnrichers.withResultConfirmed(whoPlaysIn(game), game.resultConfirmed()),
                gamePermissionPrincipals.build(principal));
    }

    private ResourceAttributeEnricher whoPlaysIn(GameAccess game) {
        List<Long> playing = List.copyOf(
                gameAthleteRepository.findUserIdsByGameId(game.scope().gameId()));
        return RosterResources.gameWithAthletes(game.scope(), game.ownership(), playing);
    }

    void requireAdding(Long userId, GameAccess game, PlaygroundPrincipal principal) {
        require(
                RosterResources.GAME_SIDE,
                PlaygroundResourceAction.ADD_USER,
                side(game, List.of(), userId),
                gamePermissionPrincipals.build(principal));
    }

    void requireLeaving(GameAccess game, PlaygroundPrincipal principal) {
        require(
                RosterResources.GAME_SIDE,
                PlaygroundResourceAction.REMOVE_USER,
                side(game, List.of(principal.id()), principal.id()),
                gamePermissionPrincipals.build(principal));
    }

    private static ResourceAttributeEnricher side(GameAccess game, List<Long> memberUserIds, Long targetUserId) {
        return RosterResources.side(
                game.scope(),
                game.ownership(),
                game.placeUserIds(),
                memberUserIds,
                game.resultConfirmed(),
                targetUserId);
    }

    private void require(
            String kind,
            PlaygroundResourceAction action,
            ResourceAttributeEnricher attributes,
            PermissionPrincipal principal) {
        if (!allows(kind, action, attributes, principal)) {
            throw new AccessDeniedException("User cannot " + action + " on " + kind);
        }
    }

    private boolean allows(
            String kind,
            PlaygroundResourceAction action,
            ResourceAttributeEnricher attributes,
            PermissionPrincipal principal) {
        PermissionResource resource = PermissionResource.builder()
                .kind(kind)
                .attributes(attributes.enrich())
                .build();
        return Boolean.TRUE.equals(permissionService
                .hasPermission(principal, new PermissionActionsOnResource(resource, action))
                .get(action));
    }
}
