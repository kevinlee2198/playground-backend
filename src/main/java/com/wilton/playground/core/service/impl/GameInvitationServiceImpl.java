package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;
import static com.wilton.playground.core.service.impl.GameServiceImpl.GAME_RESOURCE_NAME;

import com.wilton.playground.common.core.GameInvitationStatus;
import com.wilton.playground.common.core.GameStatus;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.AlreadyInvitedException;
import com.wilton.playground.common.exception.AlreadyParticipantException;
import com.wilton.playground.common.exception.GameCompleteException;
import com.wilton.playground.common.exception.InvalidInvitationStatusException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.UserBlockedException;
import com.wilton.playground.common.notification.NotificationTemplate;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameInvitation;
import com.wilton.playground.core.repository.GameInvitationRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameInvitationService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameParticipantUserIdResolver;
import com.wilton.playground.core.service.dto.SendGameInvitationsServiceResult;
import com.wilton.playground.core.service.dto.SendGameInvitationsServiceResult.SendGameInvitationItemServiceResult;
import com.wilton.playground.notification.service.NotificationService;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.domain.FriendshipStatus;
import com.wilton.playground.user.repository.FriendshipRepository;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Window;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GameInvitationServiceImpl implements GameInvitationService {

    private final GameInvitationRepository gameInvitationRepository;
    private final GameRepository gameRepository;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final PermissionService permissionService;
    private final GameOwnershipResolver gameOwnershipResolver;
    private final GameParticipantUserIdResolver gameParticipantUserIdResolver;
    private final FriendshipRepository friendshipRepository;
    private final NotificationService notificationService;

    @Autowired
    public GameInvitationServiceImpl(
            GameInvitationRepository gameInvitationRepository,
            GameRepository gameRepository,
            PlaygroundUserRepository playgroundUserRepository,
            PermissionService permissionService,
            GameOwnershipResolver gameOwnershipResolver,
            GameParticipantUserIdResolver gameParticipantUserIdResolver,
            FriendshipRepository friendshipRepository,
            NotificationService notificationService) {
        this.gameInvitationRepository = gameInvitationRepository;
        this.gameRepository = gameRepository;
        this.playgroundUserRepository = playgroundUserRepository;
        this.permissionService = permissionService;
        this.gameOwnershipResolver = gameOwnershipResolver;
        this.gameParticipantUserIdResolver = gameParticipantUserIdResolver;
        this.friendshipRepository = friendshipRepository;
        this.notificationService = notificationService;
    }

    @Override
    @Transactional
    public GameInvitation sendInvitation(Long gameId, String inviteeUserId, PlaygroundPrincipal principal) {
        Game game = gameRepository
                .findById(gameId)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", gameId));

        var ownership = gameOwnershipResolver.resolve(gameId);
        canUserPerformActionStrict(
                permissionService,
                principal,
                GAME_RESOURCE_NAME,
                game,
                PlaygroundResourceAction.SEND_INVITATION,
                ResourceAttributeEnrichers.gameOwnership(ownership.ownerId(), ownership.editorIds()));

        if (game.getGameStatus() == GameStatus.COMPLETE) {
            throw new GameCompleteException(gameId);
        }

        Set<String> participantUserIds = gameParticipantUserIdResolver.resolveParticipantUserIds(gameId);
        return sendInvitationInternal(game, gameId, inviteeUserId, principal, ownership, participantUserIds);
    }

    @Override
    @Transactional
    public SendGameInvitationsServiceResult sendInvitations(
            Long gameId, List<String> inviteeUserIds, PlaygroundPrincipal principal) {
        Game game = gameRepository
                .findById(gameId)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", gameId));

        var ownership = gameOwnershipResolver.resolve(gameId);
        canUserPerformActionStrict(
                permissionService,
                principal,
                GAME_RESOURCE_NAME,
                game,
                PlaygroundResourceAction.SEND_INVITATION,
                ResourceAttributeEnrichers.gameOwnership(ownership.ownerId(), ownership.editorIds()));

        if (game.getGameStatus() == GameStatus.COMPLETE) {
            throw new GameCompleteException(gameId);
        }

        Set<String> participantUserIds = gameParticipantUserIdResolver.resolveParticipantUserIds(gameId);

        List<SendGameInvitationItemServiceResult> results = new ArrayList<>();
        for (String inviteeUserId : inviteeUserIds) {
            try {
                GameInvitation invitation =
                        sendInvitationInternal(game, gameId, inviteeUserId, principal, ownership, participantUserIds);
                results.add(new SendGameInvitationItemServiceResult(inviteeUserId, invitation, null));
            } catch (Exception e) {
                results.add(new SendGameInvitationItemServiceResult(inviteeUserId, null, e));
            }
        }
        return new SendGameInvitationsServiceResult(results);
    }

    private GameInvitation sendInvitationInternal(
            Game game,
            Long gameId,
            String inviteeUserId,
            PlaygroundPrincipal principal,
            GameOwnershipResolver.GameOwnership ownership,
            Set<String> participantUserIds) {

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

        Optional<GameInvitation> existingOpt = gameInvitationRepository.findByGameIdAndInviteeId(gameId, inviteeUserId);
        if (existingOpt.isPresent()) {
            GameInvitation existing = existingOpt.get();
            if (existing.getStatus() == GameInvitationStatus.PENDING) {
                throw new AlreadyInvitedException(inviteeUserId, gameId);
            }
            existing.setStatus(GameInvitationStatus.PENDING);
            existing.setInviter(playgroundUserRepository.getReferenceById(principal.id()));
            existing.setAcceptedDate(null);
            GameInvitation saved = gameInvitationRepository.save(existing);
            sendInvitationNotification(saved, inviteeUserId, gameId, principal);
            return saved;
        }

        GameInvitation invitation = new GameInvitation();
        invitation.setGame(game);
        invitation.setInviter(playgroundUserRepository.getReferenceById(principal.id()));
        invitation.setInvitee(playgroundUserRepository.getReferenceById(inviteeUserId));
        invitation.setStatus(GameInvitationStatus.PENDING);
        GameInvitation saved = gameInvitationRepository.save(invitation);
        sendInvitationNotification(saved, inviteeUserId, gameId, principal);
        return saved;
    }

    private void sendInvitationNotification(
            GameInvitation invitation, String inviteeUserId, Long gameId, PlaygroundPrincipal principal) {
        notificationService.createNotification(
                CreateNotificationRequest.builder()
                        .recipientId(inviteeUserId)
                        .template(NotificationTemplate.GAME_INVITATION_RECEIVED)
                        .tokenMap(Map.of(
                                "gameId", gameId,
                                "inviterId", principal.id(),
                                "invitationId", invitation.getId()))
                        .build(),
                principal);
    }

    @Override
    @Transactional
    public GameInvitation acceptInvitation(Long invitationId, PlaygroundPrincipal principal) {
        GameInvitation invitation = gameInvitationRepository
                .findById(invitationId)
                .orElseThrow(() -> new ResourceNotFoundException("game_invitation", "id", invitationId));

        if (!invitation.getInvitee().getId().equals(principal.id())) {
            throw new ResourceNotFoundException("game_invitation", "id", invitationId);
        }

        if (invitation.getStatus() != GameInvitationStatus.PENDING) {
            throw new InvalidInvitationStatusException(invitation.getStatus());
        }

        invitation.setStatus(GameInvitationStatus.ACCEPTED);
        invitation.setAcceptedDate(Instant.now());
        return gameInvitationRepository.save(invitation);
    }

    @Override
    @Transactional
    public void declineInvitation(Long invitationId, PlaygroundPrincipal principal) {
        GameInvitation invitation = gameInvitationRepository
                .findById(invitationId)
                .orElseThrow(() -> new ResourceNotFoundException("game_invitation", "id", invitationId));

        if (!invitation.getInvitee().getId().equals(principal.id())) {
            throw new ResourceNotFoundException("game_invitation", "id", invitationId);
        }

        if (invitation.getStatus() != GameInvitationStatus.PENDING) {
            throw new InvalidInvitationStatusException(invitation.getStatus());
        }

        gameInvitationRepository.delete(invitation);
    }

    @Override
    @Transactional
    public GameInvitation cancelInvitation(Long invitationId, PlaygroundPrincipal principal) {
        GameInvitation invitation = gameInvitationRepository
                .findById(invitationId)
                .orElseThrow(() -> new ResourceNotFoundException("game_invitation", "id", invitationId));

        Long gameId = invitation.getGame().getId();
        Game game = gameRepository
                .findById(gameId)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", gameId));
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
        return gameInvitationRepository.save(invitation);
    }

    @Override
    @Transactional(readOnly = true)
    public Window<GameInvitation> getGameInvitations(Long gameId, GameInvitationStatus status, Scrollable scrollable) {
        if (status != null) {
            return gameInvitationRepository.findByGameIdAndStatus(
                    gameId, status, scrollable.position(), scrollable.limit(), scrollable.sort());
        }
        return gameInvitationRepository.findByGameId(
                gameId, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional(readOnly = true)
    public GameInvitation getViewerInvitation(Long gameId, String userId) {
        if (userId == null) {
            return null;
        }
        return gameInvitationRepository
                .findByGameIdAndInviteeId(gameId, userId)
                .filter(inv -> inv.getStatus() == GameInvitationStatus.PENDING
                        || inv.getStatus() == GameInvitationStatus.ACCEPTED)
                .orElse(null);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, GameInvitation> getViewerInvitationsByGameIds(Set<Long> gameIds, String userId) {
        if (userId == null || gameIds.isEmpty()) {
            return Map.of();
        }
        var scrollable = Scrollable.ofSize(gameIds.size());
        List<GameInvitationStatus> statuses = List.of(GameInvitationStatus.PENDING, GameInvitationStatus.ACCEPTED);
        Window<GameInvitation> window = gameInvitationRepository.findByGameIdInAndInviteeIdAndStatusIn(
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

    private void checkBlocked(String principalId, String inviteeUserId) {
        friendshipRepository
                .findByRequesterIdAndAddresseeIdAndFriendshipStatus(
                        principalId, inviteeUserId, FriendshipStatus.BLOCKED)
                .ifPresent(f -> {
                    throw new UserBlockedException(inviteeUserId);
                });
        friendshipRepository
                .findByRequesterIdAndAddresseeIdAndFriendshipStatus(
                        inviteeUserId, principalId, FriendshipStatus.BLOCKED)
                .ifPresent(f -> {
                    throw new UserBlockedException(inviteeUserId);
                });
    }
}
