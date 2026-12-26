package com.wilton.playground.core.service.impl;

import static com.wilton.playground.core.security.GameVisibilityAttributeMaps.GAME_RESOURCE_NAME;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.Action;
import com.wilton.playground.common.shared.GameRole;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameMember;
import com.wilton.playground.core.repository.GameMemberRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameMemberService;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.GameWriteGate.GameParentLock;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.FollowService;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Window;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class GameMemberServiceImpl implements GameMemberService {
    private final GameMemberRepository gameMemberRepository;
    private final GameRepository gameRepository;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final GameWriteGate gameWriteGate;
    private final GameEventPublisher gameEventPublisher;
    private final FollowService followService;
    private final GameActions gameActions;

    @Autowired
    GameMemberServiceImpl(
            GameMemberRepository gameMemberRepository,
            GameRepository gameRepository,
            PlaygroundUserRepository playgroundUserRepository,
            GameWriteGate gameWriteGate,
            GameEventPublisher gameEventPublisher,
            FollowService followService,
            GameActions gameActions) {
        this.gameMemberRepository = gameMemberRepository;
        this.gameRepository = gameRepository;
        this.playgroundUserRepository = playgroundUserRepository;
        this.gameWriteGate = gameWriteGate;
        this.gameEventPublisher = gameEventPublisher;
        this.followService = followService;
        this.gameActions = gameActions;
    }

    @Override
    @Transactional
    public GameMember addEditor(Long gameId, Long userId, PlaygroundPrincipal principal) {
        Game game = lockGameToManageEditors(gameId, principal);

        Optional<GameMember> existing = gameMemberRepository.findByGame_IdAndUser_Id(gameId, userId);
        if (existing.isPresent()) {
            return existing.get();
        }

        GameMember member = new GameMember();
        member.setGame(game);
        member.setUser(findNewMember(userId, principal));
        member.setRole(GameRole.EDITOR);
        GameMember saved = gameMemberRepository.save(member);
        gameEventPublisher.pushGameChanged(gameId);
        return saved;
    }

    @Override
    @Transactional
    public GameMember removeEditor(Long gameId, Long userId, PlaygroundPrincipal principal) {
        lockGameToManageEditors(gameId, principal);

        GameMember member = gameMemberRepository
                .findByGame_IdAndUser_Id(gameId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("game_member", "userId", userId));

        if (member.getRole() == GameRole.OWNER) {
            throw new WrongStateException();
        }

        gameMemberRepository.delete(member);
        gameEventPublisher.pushGameChanged(gameId);
        return member;
    }

    @Override
    @Transactional
    public GameMember transferOwnership(Long gameId, Long userId, PlaygroundPrincipal principal) {
        Game game = lockGameToManageEditors(gameId, principal);

        GameMember currentOwner = gameMemberRepository
                .findByGame_IdAndUser_Id(gameId, principal.id())
                .orElseThrow(() -> new IllegalStateException("Current owner membership not found"));
        currentOwner.setRole(GameRole.EDITOR);
        gameMemberRepository.save(currentOwner);

        GameMember newOwner = gameMemberRepository
                .findByGame_IdAndUser_Id(gameId, userId)
                .orElseGet(() -> {
                    GameMember m = new GameMember();
                    m.setGame(game);
                    m.setUser(findNewMember(userId, principal));
                    return m;
                });
        newOwner.setRole(GameRole.OWNER);
        GameMember saved = gameMemberRepository.save(newOwner);
        if (!userId.equals(principal.id())) {
            gameEventPublisher.pushGameChanged(gameId);
        }
        return saved;
    }

    private PlaygroundUser findNewMember(Long userId, PlaygroundPrincipal principal) {
        return playgroundUserRepository
                .findById(userId)
                .filter(user -> !followService.isEitherUserBlocked(principal.id(), userId))
                .orElseThrow(() -> new ResourceNotFoundException("user", "id", userId));
    }

    private Game lockGameToManageEditors(Long gameId, PlaygroundPrincipal principal) {
        GameParentLock parentLock = gameWriteGate.lockParentsOf(List.of(gameId));
        Game game = gameRepository
                .findWithLockById(gameId)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", gameId));
        parentLock.requireCovers(game);
        gameActions.require(Set.of(GameQuestion.ofGame(gameId, Action.MANAGE_EDITORS)), game, parentLock, principal);
        return game;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<GameMember> getMembers(Long gameId, Scrollable scrollable) {
        return gameMemberRepository.findByGame_Id(gameId, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional(readOnly = true)
    public GameRole getViewerRole(Long gameId, Long userId) {
        if (userId == null) {
            return null;
        }
        return gameMemberRepository
                .findByGame_IdAndUser_Id(gameId, userId)
                .map(GameMember::getRole)
                .orElse(null);
    }
}
