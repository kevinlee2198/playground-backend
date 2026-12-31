package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformAction;
import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;
import static com.wilton.playground.core.security.GameVisibilityAttributeMaps.GAME_RESOURCE_NAME;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.DuplicateException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.ComingGames;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameInvitation;
import com.wilton.playground.core.domain.GameInvitationStatus;
import com.wilton.playground.core.repository.GameInvitationRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.GameAction;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameAthleteUserIdResolver;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameInvitationService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.core.service.dto.SentGameInvitations;
import com.wilton.playground.core.service.dto.event.AthleteCannotComeEvent;
import com.wilton.playground.core.service.dto.event.GameInvitationNotificationEvent;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.FollowService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

@Service
class GameInvitationServiceImpl implements GameInvitationService {

    private static final Logger log = LoggerFactory.getLogger(GameInvitationServiceImpl.class);

    private final GameInvitationRepository gameInvitationRepository;
    private final GameRepository gameRepository;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final PermissionService permissionService;
    private final GamePermissionPrincipals gamePermissionPrincipals;
    private final GameOwnershipResolver gameOwnershipResolver;
    private final GameAthleteUserIdResolver gameAthleteUserIdResolver;
    private final FollowService followService;
    private final ApplicationEventPublisher applicationEventPublisher;
    private final GameWriteGate gameWriteGate;
    private final GameEventPublisher gameEventPublisher;
    private final GameActions gameActions;

    @Autowired
    GameInvitationServiceImpl(
            GameInvitationRepository gameInvitationRepository,
            GameRepository gameRepository,
            PlaygroundUserRepository playgroundUserRepository,
            PermissionService permissionService,
            GamePermissionPrincipals gamePermissionPrincipals,
            GameOwnershipResolver gameOwnershipResolver,
            GameAthleteUserIdResolver gameAthleteUserIdResolver,
            FollowService followService,
            ApplicationEventPublisher applicationEventPublisher,
            GameWriteGate gameWriteGate,
            GameEventPublisher gameEventPublisher,
            GameActions gameActions) {
        this.gameInvitationRepository = gameInvitationRepository;
        this.gameRepository = gameRepository;
        this.playgroundUserRepository = playgroundUserRepository;
        this.permissionService = permissionService;
        this.gamePermissionPrincipals = gamePermissionPrincipals;
        this.gameOwnershipResolver = gameOwnershipResolver;
        this.gameAthleteUserIdResolver = gameAthleteUserIdResolver;
        this.followService = followService;
        this.applicationEventPublisher = applicationEventPublisher;
        this.gameWriteGate = gameWriteGate;
        this.gameEventPublisher = gameEventPublisher;
        this.gameActions = gameActions;
    }

    @Override
    @Transactional
    public SentGameInvitations sendInvitations(Long gameId, List<Long> inviteeUserIds, PlaygroundPrincipal principal) {
        LockedGame locked = gameWriteGate
                .lockForWrite(gameId)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", gameId));
        gameActions.require(Set.of(GameQuestion.ofGame(gameId, GameAction.INVITE)), locked, principal);

        var ownership = gameOwnershipResolver.resolve(gameId);
        Set<Long> placeUserIds = gameAthleteUserIdResolver.resolvePlaceUserIds(gameId);

        List<GameInvitation> invitations = new ArrayList<>();
        List<Long> notInvited = new ArrayList<>();
        boolean sent = false;
        for (Long inviteeUserId : new LinkedHashSet<>(inviteeUserIds)) {
            GameInvitation existing = gameInvitationRepository
                    .findByGame_IdAndInvitee_Id(gameId, inviteeUserId)
                    .orElse(null);
            if (existing != null && isOpen(existing)) {
                invitations.add(existing);
                continue;
            }
            try {
                invitations.add(invite(locked.game(), inviteeUserId, existing, principal, ownership, placeUserIds));
                sent = true;
            } catch (ResourceNotFoundException | DuplicateException _) {
                notInvited.add(inviteeUserId);
            }
        }
        if (sent) {
            gameEventPublisher.pushGameChanged(gameId);
        }
        return new SentGameInvitations(invitations, notInvited);
    }

    private GameInvitation invite(
            Game game,
            Long inviteeUserId,
            GameInvitation closedInvitation,
            PlaygroundPrincipal principal,
            GameOwnershipResolver.GameOwnership ownership,
            Set<Long> placeUserIds) {
        playgroundUserRepository
                .findById(inviteeUserId)
                .orElseThrow(() -> new ResourceNotFoundException("user", "id", inviteeUserId));

        if (inviteeUserId.equals(principal.id())
                || inviteeUserId.equals(ownership.ownerId())
                || ownership.editorIds().contains(inviteeUserId)
                || placeUserIds.contains(inviteeUserId)) {
            throw new DuplicateException();
        }

        checkBlocked(principal.id(), inviteeUserId);

        GameInvitation invitation = closedInvitation;
        if (invitation == null) {
            invitation = new GameInvitation();
            invitation.setGame(game);
            invitation.setInvitee(playgroundUserRepository.getReferenceById(inviteeUserId));
        }
        invitation.setStatus(GameInvitationStatus.PENDING);
        invitation.setInviter(playgroundUserRepository.getReferenceById(principal.id()));
        invitation.setAcceptedDate(null);
        GameInvitation saved = gameInvitationRepository.save(invitation);
        sendInvitationNotification(saved, principal);
        log.debug("Game invitation sent");
        return saved;
    }

    private void sendInvitationNotification(GameInvitation invitation, PlaygroundPrincipal principal) {
        applicationEventPublisher.publishEvent(new GameInvitationNotificationEvent(
                invitation.getInvitee().getId(), invitation.getGame().getId(), principal.id(), invitation.getId()));
    }

    @Override
    @Transactional
    public GameInvitation acceptInvitation(Long invitationId, PlaygroundPrincipal principal) {
        GameInvitation invitation = findInvitationForInvitee(invitationId, principal);
        if (invitation.getStatus() == GameInvitationStatus.ACCEPTED) {
            return invitation;
        }
        requireOpen(invitation);
        invitation.setStatus(GameInvitationStatus.ACCEPTED);
        invitation.setAcceptedDate(Instant.now());
        GameInvitation saved = gameInvitationRepository.save(invitation);
        gameEventPublisher.pushGameChanged(saved.getGame().getId());
        log.debug("Game invitation accepted");
        return saved;
    }

    @Override
    @Transactional
    public void declineInvitation(Long invitationId, PlaygroundPrincipal principal) {
        GameInvitation invitation = findInvitationForInvitee(invitationId, principal);
        requireOpen(invitation);
        gameInvitationRepository.delete(invitation);
        Game game = invitation.getGame();
        boolean hasAPlace =
                gameAthleteUserIdResolver.resolvePlaceUserIds(game.getId()).contains(principal.id());
        if (ComingGames.isComing(game, Instant.now()) && !hasAPlace) {
            applicationEventPublisher.publishEvent(new AthleteCannotComeEvent(
                    game.getId(), principal.id(), false, invitation.getInviter().getId()));
        }
        gameEventPublisher.pushGameChanged(game.getId());
        log.debug("Game invitation declined");
    }

    private static boolean isOpen(GameInvitation invitation) {
        return invitation.getStatus() == GameInvitationStatus.PENDING;
    }

    private static void requireOpen(GameInvitation invitation) {
        if (!isOpen(invitation)) {
            throw new WrongStateException();
        }
    }

    private GameInvitation findInvitationForInvitee(Long invitationId, PlaygroundPrincipal principal) {
        GameInvitation invitation = gameInvitationRepository
                .findWithLockById(invitationId)
                .orElseThrow(() -> new ResourceNotFoundException("game_invitation", "id", invitationId));

        if (!invitation.getInvitee().getId().equals(principal.id())) {
            throw new ResourceNotFoundException("game_invitation", "id", invitationId);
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
        canUserPerformActionStrict(
                permissionService,
                gamePermissionPrincipals.build(principal),
                GAME_RESOURCE_NAME,
                game,
                PlaygroundResourceAction.CANCEL_INVITATION,
                RosterResources.game(GameAuthScope.of(game), gameOwnershipResolver.resolve(gameId)));

        requireOpen(invitation);

        invitation.setStatus(GameInvitationStatus.CANCELLED);
        GameInvitation saved = gameInvitationRepository.save(invitation);
        gameEventPublisher.pushGameChanged(gameId);
        log.debug("Game invitation cancelled");
        return saved;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<GameInvitation> getGameInvitations(
            Long gameId, GameInvitationStatus status, Scrollable scrollable, PlaygroundPrincipal principal) {
        if (!maySeeInvitations(gameId, principal)) {
            return Window.from(List.of(), _ -> ScrollPosition.keyset(), false);
        }
        if (status != null) {
            return gameInvitationRepository.findByGame_IdAndStatus(
                    gameId, status, scrollable.position(), scrollable.limit(), scrollable.sort());
        }
        return gameInvitationRepository.findByGame_Id(
                gameId, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    private boolean maySeeInvitations(Long gameId, PlaygroundPrincipal principal) {
        return gameRepository
                .findById(gameId)
                .filter(game -> canUserPerformAction(
                        permissionService,
                        gamePermissionPrincipals.build(principal),
                        GAME_RESOURCE_NAME,
                        game,
                        PlaygroundResourceAction.SEND_INVITATION,
                        RosterResources.game(GameAuthScope.of(game), gameOwnershipResolver.resolve(gameId))))
                .isPresent();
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
        if (CollectionUtils.isEmpty(ids)) {
            return List.of();
        }
        return gameInvitationRepository.findAllById(ids);
    }

    private void checkBlocked(Long principalId, Long inviteeUserId) {
        if (followService.isEitherUserBlocked(principalId, inviteeUserId)) {
            throw new ResourceNotFoundException("user", "id", inviteeUserId);
        }
    }
}
