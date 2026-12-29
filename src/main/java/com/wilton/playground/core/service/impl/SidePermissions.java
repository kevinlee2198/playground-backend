package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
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

    private final GameRepository gameRepository;
    private final GameOwnershipResolver gameOwnershipResolver;
    private final GameInviteeResolver gameInviteeResolver;
    private final GamePermissionPrincipals gamePermissionPrincipals;
    private final PermissionService permissionService;

    @Autowired
    SidePermissions(
            GameRepository gameRepository,
            GameOwnershipResolver gameOwnershipResolver,
            GameInviteeResolver gameInviteeResolver,
            GamePermissionPrincipals gamePermissionPrincipals,
            PermissionService permissionService) {
        this.gameRepository = gameRepository;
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
        require(action, game, List.of(), null, principal);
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
        PermissionResource side = PermissionResource.builder()
                .kind(RosterResources.GAME_SIDE)
                .attributes(RosterResources.side(
                                game.scope(), game.ownership(), game.invitees(), memberUserIds, targetUserId)
                        .enrich())
                .build();
        if (!Boolean.TRUE.equals(permissionService
                .hasPermission(gamePermissionPrincipals.build(principal), new PermissionActionsOnResource(side, action))
                .get(action))) {
            throw new AccessDeniedException("User cannot " + action + " on " + RosterResources.GAME_SIDE);
        }
    }
}
