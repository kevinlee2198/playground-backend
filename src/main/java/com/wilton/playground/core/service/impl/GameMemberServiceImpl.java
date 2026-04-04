package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;
import static com.wilton.playground.core.service.impl.GameServiceImpl.GAME_RESOURCE_NAME;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameRole;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameMember;
import com.wilton.playground.core.repository.GameMemberRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameMemberService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Window;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GameMemberServiceImpl implements GameMemberService {
    private final GameMemberRepository gameMemberRepository;
    private final GameRepository gameRepository;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final PermissionService permissionService;
    private final GameOwnershipResolver gameOwnershipResolver;

    @Autowired
    public GameMemberServiceImpl(
            GameMemberRepository gameMemberRepository,
            GameRepository gameRepository,
            PlaygroundUserRepository playgroundUserRepository,
            PermissionService permissionService,
            GameOwnershipResolver gameOwnershipResolver) {
        this.gameMemberRepository = gameMemberRepository;
        this.gameRepository = gameRepository;
        this.playgroundUserRepository = playgroundUserRepository;
        this.permissionService = permissionService;
        this.gameOwnershipResolver = gameOwnershipResolver;
    }

    @Override
    @Transactional
    public GameMember addEditor(Long gameId, String userId, PlaygroundPrincipal principal) {
        Game game = gameRepository
                .findById(gameId)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", gameId));
        var ownership = gameOwnershipResolver.resolve(gameId);
        canUserPerformActionStrict(
                permissionService,
                principal,
                GAME_RESOURCE_NAME,
                game,
                PlaygroundResourceAction.ADD_EDITOR,
                ResourceAttributeEnrichers.gameOwnership(ownership.ownerId(), ownership.editorIds()));

        gameMemberRepository.findByGameIdAndUserId(gameId, userId).ifPresent(existing -> {
            throw new IllegalStateException("User already has role " + existing.getRole() + " in this game");
        });

        GameMember member = new GameMember();
        member.setGame(game);
        member.setUser(playgroundUserRepository
                .findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("user", "id", userId)));
        member.setRole(GameRole.EDITOR);
        return gameMemberRepository.save(member);
    }

    @Override
    @Transactional
    public GameMember removeEditor(Long gameId, String userId, PlaygroundPrincipal principal) {
        Game game = gameRepository
                .findById(gameId)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", gameId));
        var ownership = gameOwnershipResolver.resolve(gameId);
        canUserPerformActionStrict(
                permissionService,
                principal,
                GAME_RESOURCE_NAME,
                game,
                PlaygroundResourceAction.REMOVE_EDITOR,
                ResourceAttributeEnrichers.gameOwnership(ownership.ownerId(), ownership.editorIds()));

        GameMember member = gameMemberRepository
                .findByGameIdAndUserId(gameId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("game_member", "userId", userId));

        if (member.getRole() == GameRole.OWNER) {
            throw new IllegalStateException("Cannot remove the owner. Use transferOwnership first.");
        }

        gameMemberRepository.delete(member);
        return member;
    }

    @Override
    @Transactional
    public GameMember transferOwnership(Long gameId, String userId, PlaygroundPrincipal principal) {
        Game game = gameRepository
                .findById(gameId)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", gameId));
        var ownership = gameOwnershipResolver.resolve(gameId);
        canUserPerformActionStrict(
                permissionService,
                principal,
                GAME_RESOURCE_NAME,
                game,
                PlaygroundResourceAction.TRANSFER_OWNERSHIP,
                ResourceAttributeEnrichers.gameOwnership(ownership.ownerId(), ownership.editorIds()));

        GameMember currentOwner = gameMemberRepository
                .findByGameIdAndUserId(gameId, principal.id())
                .orElseThrow(() -> new IllegalStateException("Current owner membership not found"));
        currentOwner.setRole(GameRole.EDITOR);
        gameMemberRepository.save(currentOwner);

        GameMember newOwner = gameMemberRepository
                .findByGameIdAndUserId(gameId, userId)
                .orElseGet(() -> {
                    GameMember m = new GameMember();
                    m.setGame(game);
                    m.setUser(playgroundUserRepository
                            .findById(userId)
                            .orElseThrow(() -> new ResourceNotFoundException("user", "id", userId)));
                    return m;
                });
        newOwner.setRole(GameRole.OWNER);
        return gameMemberRepository.save(newOwner);
    }

    @Override
    @Transactional(readOnly = true)
    public Window<GameMember> getMembers(Long gameId, Scrollable scrollable) {
        return gameMemberRepository.findByGameId(gameId, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional(readOnly = true)
    public GameRole getViewerRole(Long gameId, String userId) {
        if (userId == null) {
            return null;
        }
        return gameMemberRepository
                .findByGameIdAndUserId(gameId, userId)
                .map(GameMember::getRole)
                .orElse(null);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, GameRole> getMembersByGameIds(Set<Long> gameIds, String userId) {
        var s = Scrollable.ofSize(gameIds.size());
        return gameMemberRepository.findByGameIdInAndUserId(gameIds, userId, s.position(), s.limit(), s.sort()).stream()
                .collect(Collectors.toMap(m -> m.getGame().getId(), GameMember::getRole));
    }
}
