package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.ResourceAttributeEnricher;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.repository.GameAthleteRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.GameInviteeResolver;
import com.wilton.playground.core.service.GameInviteeResolver.GameInvitees;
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

    record GameAccess(GameAuthScope scope, GameOwnership ownership, GameInvitees invitees) {}

    private static final String GAME = "game";

    private final GameRepository gameRepository;
    private final GameAthleteRepository gameAthleteRepository;
    private final GameOwnershipResolver gameOwnershipResolver;
    private final GameInviteeResolver gameInviteeResolver;
    private final GamePermissionPrincipals gamePermissionPrincipals;
    private final PermissionService permissionService;

    @Autowired
    SidePermissions(
            GameRepository gameRepository,
            GameAthleteRepository gameAthleteRepository,
            GameOwnershipResolver gameOwnershipResolver,
            GameInviteeResolver gameInviteeResolver,
            GamePermissionPrincipals gamePermissionPrincipals,
            PermissionService permissionService) {
        this.gameRepository = gameRepository;
        this.gameAthleteRepository = gameAthleteRepository;
        this.gameOwnershipResolver = gameOwnershipResolver;
        this.gameInviteeResolver = gameInviteeResolver;
        this.gamePermissionPrincipals = gamePermissionPrincipals;
        this.permissionService = permissionService;
    }

    Optional<GameAccess> beforeTheLock(Long gameId) {
        return gameRepository.findAuthRowsByIdIn(List.of(gameId)).stream()
                .findFirst()
                .map(row -> accessTo(GameAuthScope.of(row)))
                .filter(game -> game.ownership().ownerId() != null);
    }

    GameAccess behindTheLock(LockedGame locked) {
        return accessTo(GameAuthScope.of(locked.game()));
    }

    private GameAccess accessTo(GameAuthScope scope) {
        return new GameAccess(
                scope, gameOwnershipResolver.resolve(scope.gameId()), gameInviteeResolver.resolve(scope.gameId()));
    }

    void requireOrganizer(PlaygroundResourceAction action, GameAccess game, PlaygroundPrincipal principal) {
        requireOrganizerOrCaptain(action, game, null, principal);
    }

    boolean isOrganizer(PlaygroundResourceAction action, GameAccess game, PlaygroundPrincipal principal) {
        return isOrganizerOrCaptain(action, game, null, principal);
    }

    void requireOrganizerOrCaptain(
            PlaygroundResourceAction action, GameAccess game, Long leagueTeamId, PlaygroundPrincipal principal) {
        if (!isOrganizerOrCaptain(action, game, leagueTeamId, principal)) {
            throw denied(action, RosterResources.GAME_SIDE);
        }
    }

    private boolean isOrganizerOrCaptain(
            PlaygroundResourceAction action, GameAccess game, Long leagueTeamId, PlaygroundPrincipal principal) {
        return allows(
                RosterResources.GAME_SIDE,
                action,
                RosterResources.sideOfLeagueTeam(game.scope(), game.ownership(), game.invitees(), leagueTeamId),
                leagueTeamId == null
                        ? gamePermissionPrincipals.build(principal)
                        : gamePermissionPrincipals.buildWithLeagueTeams(principal));
    }

    void requireBringingAGuest(GameAccess game, PlaygroundPrincipal principal) {
        List<Long> playing = List.copyOf(
                gameAthleteRepository.findUserIdsByGameId(game.scope().gameId()));
        if (!allows(
                GAME,
                PlaygroundResourceAction.BRING_GUEST,
                RosterResources.bringingAGuest(game.scope(), game.ownership(), playing),
                gamePermissionPrincipals.build(principal))) {
            throw denied(PlaygroundResourceAction.BRING_GUEST, GAME);
        }
    }

    void requireAdding(Long userId, GameAccess game, PlaygroundPrincipal principal) {
        require(PlaygroundResourceAction.ADD_USER, game, List.of(), userId, principal);
    }

    void requireLeaving(GameAccess game, PlaygroundPrincipal principal) {
        require(PlaygroundResourceAction.REMOVE_USER, game, List.of(principal.id()), principal.id(), principal);
    }

    private void require(
            PlaygroundResourceAction action,
            GameAccess game,
            List<Long> memberUserIds,
            Long targetUserId,
            PlaygroundPrincipal principal) {
        if (!allows(
                RosterResources.GAME_SIDE,
                action,
                RosterResources.side(game.scope(), game.ownership(), game.invitees(), memberUserIds, targetUserId),
                gamePermissionPrincipals.build(principal))) {
            throw denied(action, RosterResources.GAME_SIDE);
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

    private static AccessDeniedException denied(PlaygroundResourceAction action, String kind) {
        return new AccessDeniedException("User cannot " + action + " on " + kind);
    }
}
