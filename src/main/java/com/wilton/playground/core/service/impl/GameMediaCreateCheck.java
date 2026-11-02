package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameParticipantUserIdResolver;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * The one {@code game_media:create} check, shared by {@link GameMediaServiceImpl} and
 * {@link GameMediaUploadGuard}. The guard cannot inject {@code GameMediaService}: that service depends on
 * {@code ResourceService}, which depends on the guards.
 */
@Component
public class GameMediaCreateCheck {
    private static final String GAME_MEDIA_ENTITY_NAME = "game_media";

    private final PermissionService permissionService;
    private final GameParticipantUserIdResolver gameParticipantUserIdResolver;
    private final GameOwnershipResolver gameOwnershipResolver;

    @Autowired
    public GameMediaCreateCheck(
            PermissionService permissionService,
            GameParticipantUserIdResolver gameParticipantUserIdResolver,
            GameOwnershipResolver gameOwnershipResolver) {
        this.permissionService = permissionService;
        this.gameParticipantUserIdResolver = gameParticipantUserIdResolver;
        this.gameOwnershipResolver = gameOwnershipResolver;
    }

    public boolean allows(Game game, PlaygroundPrincipal principal) {
        Set<Long> participantUserIds = gameParticipantUserIdResolver.resolveParticipantUserIds(game.getId());
        var ownership = gameOwnershipResolver.resolve(game.getId());

        return SecurityUtil.canUserPerformAction(
                permissionService,
                principal,
                GAME_MEDIA_ENTITY_NAME,
                null,
                PlaygroundResourceAction.CREATE,
                ResourceAttributeEnrichers.gameContext(
                        ownership.ownerId(), ownership.editorIds(), List.copyOf(participantUserIds)));
    }
}
