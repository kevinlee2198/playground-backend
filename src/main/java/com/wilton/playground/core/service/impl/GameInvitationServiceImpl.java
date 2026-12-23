package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;
import static com.wilton.playground.core.security.GameVisibilityAttributeMaps.GAME_RESOURCE_NAME;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameInvitation;
import com.wilton.playground.core.domain.GameInvitationStatus;
import com.wilton.playground.core.exception.AlreadyInvitedException;
import com.wilton.playground.core.exception.AlreadyParticipantException;
import com.wilton.playground.core.exception.GameCompleteException;
import com.wilton.playground.core.exception.InvalidInvitationStatusException;
import com.wilton.playground.core.repository.GameInvitationRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameInvitationService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameParticipantUserIdResolver;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.GameWriteGate.GameParentLock;
import com.wilton.playground.core.service.GameWriteKind;
import com.wilton.playground.core.service.dto.SendGameInvitationsServiceResult;
import com.wilton.playground.core.service.dto.SendGameInvitationsServiceResult.SendGameInvitationItemServiceResult;
import com.wilton.playground.core.service.dto.event.GameInvitationNotificationEvent;
import com.wilton.playground.user.exception.UserBlockedException;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.FollowService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Window;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class GameInvitationServiceImpl implements GameInvitationService {

    private static final Logger log = LoggerFactory.getLogger(GameInvitationServiceImpl.class);

    private static final EnumSet<GameStatus> INVITATION_BLOCKED_STATUSES =
            EnumSet.of(GameStatus.COMPLETE, GameStatus.FINALIZED);

    private final GameInvitationRepository gameInvitationRepository;
    private final GameRepository gameRepository;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final PermissionService permissionService;
    private final GameOwnershipResolver gameOwnershipResolver;
    private final GameParticipantUserIdResolver gameParticipantUserIdResolver;
    private final FollowService followService;
    private final ApplicationEventPublisher applicationEventPublisher;
    private final GameWriteGate gameWriteGate;
    private final GameEventPublisher gameEventPublisher;

    @Autowired
    GameInvitationServiceImpl(
            GameInvitationRepository gameInvitationRepository,
            GameRepository gameRepository,
            PlaygroundUserRepository playgroundUserRepository,
            PermissionService permissionService,
            GameOwnershipResolver gameOwnershipResolver,
            GameParticipantUserIdResolver gameParticipantUserIdResolver,
            FollowService followService,
            ApplicationEventPublisher applicationEventPublisher,
            GameWriteGate gameWriteGate,
            GameEventPublisher gameEventPublisher) {
        this.gameInvitationRepository = gameInvitationRepository;
        this.gameRepository = gameRepository;
        this.playgroundUserRepository = playgroundUserRepository;
        this.permissionService = permissionService;
        this.gameOwnershipResolver = gameOwnershipResolver;
        this.gameParticipantUserIdResolver = gameParticipantUserIdResolver;
        this.followService = followService;
        this.applicationEventPublisher = applicationEventPublisher;
        this.gameWriteGate = gameWriteGate;
        this.gameEventPublisher = gameEventPublisher;
    }

    @Override
    @Transactional
    public GameInvitation sendInvitation(Long gameId, Long inviteeUserId, PlaygroundPrincipal principal) {
        GameParentLock parentLock = gameWriteGate.lockParentsOf(List.of(gameId));
        Game game = gameRepository
                .findWithLockById(gameId)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", gameId));
        parentLock.requireCovers(game);

        var ownership = gameOwnershipResolver.resolve(gameId);
        canUserPerformActionStrict(
                permissionService,
                principal,
                GAME_RESOURCE_NAME,
                game,
                PlaygroundResourceAction.SEND_INVITATION,
                ResourceAttributeEnrichers.gameOwnership(ownership.ownerId(), ownership.editorIds()));
        parentLock.requireWritable(gameId, GameWriteKind.INVITE);

        if (INVITATION_BLOCKED_STATUSES.contains(game.getGameStatus())) {
            throw new GameCompleteException(gameId);
        }

        Set<Long> participantUserIds = gameParticipantUserIdResolver.resolveParticipantUserIds(gameId);
        GameInvitation invitation =
                sendInvitationInternal(game, inviteeUserId, principal, ownership, participantUserIds);
        if (invitation != null) {
            gameEventPublisher.pushGameUpdated(gameId);
        }
        return invitation;
    }

    @Override
    @Transactional
    public SendGameInvitationsServiceResult sendInvitations(
            Long gameId, List<Long> inviteeUserIds, PlaygroundPrincipal principal) {
        GameParentLock parentLock = gameWriteGate.lockParentsOf(List.of(gameId));
        Game game = gameRepository
                .findWithLockById(gameId)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", gameId));
        parentLock.requireCovers(game);

        var ownership = gameOwnershipResolver.resolve(gameId);
        canUserPerformActionStrict(
                permissionService,
                principal,
                GAME_RESOURCE_NAME,
                game,
                PlaygroundResourceAction.SEND_INVITATION,
                ResourceAttributeEnrichers.gameOwnership(ownership.ownerId(), ownership.editorIds()));
        parentLock.requireWritable(gameId, GameWriteKind.INVITE);

        if (INVITATION_BLOCKED_STATUSES.contains(game.getGameStatus())) {
            throw new GameCompleteException(gameId);
        }

        Set<Long> participantUserIds = gameParticipantUserIdResolver.resolveParticipantUserIds(gameId);

        List<SendGameInvitationItemServiceResult> results = new ArrayList<>();
        for (Long inviteeUserId : inviteeUserIds) {
            try {
                GameInvitation invitation =
                        sendInvitationInternal(game, inviteeUserId, principal, ownership, participantUserIds);
                results.add(new SendGameInvitationItemServiceResult(inviteeUserId, invitation, null));
            } catch (ResourceNotFoundException
                    | UserBlockedException
                    | AlreadyParticipantException
                    | AlreadyInvitedException e) {
                results.add(new SendGameInvitationItemServiceResult(inviteeUserId, null, e));
            }
        }
        if (results.stream().anyMatch(result -> result.invitation() != null)) {
            gameEventPublisher.pushGameUpdated(gameId);
        }
        return new SendGameInvitationsServiceResult(results);
    }

    private GameInvitation sendInvitationInternal(
            Game game,
            Long inviteeUserId,
            PlaygroundPrincipal principal,
            GameOwnershipResolver.GameOwnership ownership,
            Set<Long> participantUserIds) {
        Long gameId = game.getId();

        playgroundUserRepository
                .findById(inviteeUserId)
                .orElseThrow(() -> new ResourceNotFoundException("user", "id", inviteeUserId));

        if (principal.id().equals(inviteeUserId)) {
            return null;
        }

        if (inviteeUserId.equals(ownership.ownerId()) || ownership.editorIds().contains(inviteeUserId)) {
            return null;
        }

        checkBlocked(principal.id(), inviteeUserId);

        if (participantUserIds.contains(inviteeUserId)) {
            throw new AlreadyParticipantException(inviteeUserId, gameId);
        }

        Optional<GameInvitation> existingOpt =
                gameInvitationRepository.findByGame_IdAndInvitee_Id(gameId, inviteeUserId);
        if (existingOpt.isPresent()) {
            GameInvitation existing = existingOpt.get();
            if (existing.getStatus() == GameInvitationStatus.PENDING) {
                throw new AlreadyInvitedException(inviteeUserId, gameId);
            }
            existing.setStatus(GameInvitationStatus.PENDING);
            existing.setInviter(playgroundUserRepository.getReferenceById(principal.id()));
            existing.setAcceptedDate(null);
            GameInvitation saved = gameInvitationRepository.save(existing);
            sendInvitationNotification(saved, principal);
            log.debug("Game invitation sent: game {}, invitee {}", gameId, inviteeUserId);
            return saved;
        }

        GameInvitation invitation = new GameInvitation();
        invitation.setGame(game);
        invitation.setInviter(playgroundUserRepository.getReferenceById(principal.id()));
        invitation.setInvitee(playgroundUserRepository.getReferenceById(inviteeUserId));
        invitation.setStatus(GameInvitationStatus.PENDING);
        GameInvitation saved = gameInvitationRepository.save(invitation);
        sendInvitationNotification(saved, principal);
        log.debug("Game invitation sent: game {}, invitee {}", gameId, inviteeUserId);
        return saved;
    }

    private void sendInvitationNotification(GameInvitation invitation, PlaygroundPrincipal principal) {
        applicationEventPublisher.publishEvent(new GameInvitationNotificationEvent(
                invitation.getInvitee().getId(), invitation.getGame().getId(), principal.id(), invitation.getId()));
    }

    @Override
    @Transactional
    public GameInvitation acceptInvitation(Long invitationId, PlaygroundPrincipal principal) {
        GameInvitation invitation = findPendingInvitationForInvitee(invitationId, principal);
        invitation.setStatus(GameInvitationStatus.ACCEPTED);
        invitation.setAcceptedDate(Instant.now());
        GameInvitation saved = gameInvitationRepository.save(invitation);
        gameEventPublisher.pushGameUpdated(saved.getGame().getId());
        log.debug("Game invitation {} accepted", invitationId);
        return saved;
    }

    @Override
    @Transactional
    public void declineInvitation(Long invitationId, PlaygroundPrincipal principal) {
        GameInvitation invitation = findPendingInvitationForInvitee(invitationId, principal);
        gameInvitationRepository.delete(invitation);
        gameEventPublisher.pushGameUpdated(invitation.getGame().getId());
        log.debug("Game invitation {} declined", invitationId);
    }

    private GameInvitation findPendingInvitationForInvitee(Long invitationId, PlaygroundPrincipal principal) {
        GameInvitation invitation = gameInvitationRepository
                .findWithLockById(invitationId)
                .orElseThrow(() -> new ResourceNotFoundException("game_invitation", "id", invitationId));

        if (!invitation.getInvitee().getId().equals(principal.id())) {
            throw new ResourceNotFoundException("game_invitation", "id", invitationId);
        }

        if (invitation.getStatus() != GameInvitationStatus.PENDING) {
            throw new InvalidInvitationStatusException(invitation.getStatus());
        }

        return invitation;
    }

    @Override
    @Transactional
    public GameInvitation cancelInvitation(Long invitationId, PlaygroundPrincipal principal) {
        GameInvitation invitation = gameInvitationRepository
                .findWithLockById(invitationId)
                .orElseThrow(() -> new ResourceNotFoundException("game_invitation", "id", invitationId));

        Game game = invitation.getGame();
        Long gameId = game.getId();
        var ownership = gameOwnershipResolver.resolve(gameId);
        canUserPerformActionStrict(
                permissionService,
                principal,
                GAME_RESOURCE_NAME,
                game,
                PlaygroundResourceAction.CANCEL_INVITATION,
                ResourceAttributeEnrichers.gameOwnership(ownership.ownerId(), ownership.editorIds()));

        if (invitation.getStatus() != GameInvitationStatus.PENDING) {
            throw new InvalidInvitationStatusException(invitation.getStatus());
        }

        invitation.setStatus(GameInvitationStatus.CANCELLED);
        GameInvitation saved = gameInvitationRepository.save(invitation);
        gameEventPublisher.pushGameUpdated(gameId);
        log.debug("Game invitation {} cancelled", invitationId);
        return saved;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<GameInvitation> getGameInvitations(Long gameId, GameInvitationStatus status, Scrollable scrollable) {
        if (status != null) {
            return gameInvitationRepository.findByGame_IdAndStatus(
                    gameId, status, scrollable.position(), scrollable.limit(), scrollable.sort());
        }
        return gameInvitationRepository.findByGame_Id(
                gameId, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, GameInvitation> getViewerInvitationsByGameIds(Set<Long> gameIds, Long userId) {
        if (userId == null || gameIds.isEmpty()) {
            return Map.of();
        }
        var scrollable = Scrollable.ofSize(gameIds.size());
        List<GameInvitationStatus> statuses = List.of(GameInvitationStatus.PENDING, GameInvitationStatus.ACCEPTED);
        Window<GameInvitation> window = gameInvitationRepository.findByGame_IdInAndInvitee_IdAndStatusIn(
                gameIds, userId, statuses, scrollable.position(), scrollable.limit(), scrollable.sort());

        return window.stream().collect(Collectors.toMap(inv -> inv.getGame().getId(), inv -> inv, (a, b) -> {
            if (a.getStatus() == GameInvitationStatus.PENDING) {
                return a;
            }
            if (b.getStatus() == GameInvitationStatus.PENDING) {
                return b;
            }
            return a.getCreatedDate().isAfter(b.getCreatedDate()) ? a : b;
        }));
    }

    @Override
    @Transactional(readOnly = true)
    public List<GameInvitation> getInvitationsByIds(Set<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        return gameInvitationRepository.findAllById(ids);
    }

    private void checkBlocked(Long principalId, Long inviteeUserId) {
        if (followService.isEitherUserBlocked(principalId, inviteeUserId)) {
            throw new UserBlockedException(inviteeUserId);
        }
    }
}
