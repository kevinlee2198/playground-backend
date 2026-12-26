package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;
import static com.wilton.playground.core.security.GameVisibilityAttributeMaps.GAME_RESOURCE_NAME;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.FullException;
import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.SizeException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.ResourceAttributeEnricher;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.Action;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GuestParticipant;
import com.wilton.playground.core.domain.GuestSource;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.domain.sport.GameMetadataEntity;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GuestParticipantRepository;
import com.wilton.playground.core.repository.IndividualParticipantRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.repository.TeamRosterRow;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameInviteeResolver;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.GameWriteGate.GameParentLock;
import com.wilton.playground.core.service.GameWriteKind;
import com.wilton.playground.core.service.ParticipantMetadataService;
import com.wilton.playground.core.service.dto.CreateIndividualParticipantRequest;
import com.wilton.playground.core.service.dto.CreateTeamInstanceRequest;
import com.wilton.playground.core.service.dto.event.GameParticipantAddedEvent;
import com.wilton.playground.core.service.dto.event.GameParticipantRemovedEvent;
import com.wilton.playground.core.service.dto.event.TeamRosterUpdatedEvent;
import com.wilton.playground.core.service.impl.RosterResources.RosterCheck;
import com.wilton.playground.user.controller.dto.HiddenUsers;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Window;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

@Service
class GameParticipantServiceImpl implements GameParticipantService {

    private static final String TEAM_INSTANCE_RESOURCE_NAME = "team-instance";
    private static final String INDIVIDUAL_PARTICIPANT_RESOURCE_NAME = "individual-participant";

    private final TeamInstanceRepository teamInstanceRepository;
    private final IndividualParticipantRepository individualParticipantRepository;
    private final GameRepository gameRepository;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final PermissionService permissionService;
    private final GameMetadataService gameMetadataService;
    private final ParticipantMetadataService participantMetadataService;
    private final GameOwnershipResolver gameOwnershipResolver;
    private final GameEventPublisher gameEventPublisher;
    private final GameInviteeResolver gameInviteeResolver;
    private final GuestParticipantRepository guestParticipantRepository;
    private final GamePermissionPrincipals gamePermissionPrincipals;
    private final GameWriteGate gameWriteGate;
    private final GameService gameService;
    private final RecordedGamePlayers recordedGamePlayers;
    private final HiddenUsers hiddenUsers;
    private final GameActions gameActions;

    @Autowired
    GameParticipantServiceImpl(
            TeamInstanceRepository teamInstanceRepository,
            IndividualParticipantRepository individualParticipantRepository,
            GameRepository gameRepository,
            PlaygroundUserRepository playgroundUserRepository,
            PermissionService permissionService,
            GameMetadataService gameMetadataService,
            ParticipantMetadataService participantMetadataService,
            GameOwnershipResolver gameOwnershipResolver,
            GameEventPublisher gameEventPublisher,
            GameInviteeResolver gameInviteeResolver,
            GuestParticipantRepository guestParticipantRepository,
            GamePermissionPrincipals gamePermissionPrincipals,
            GameWriteGate gameWriteGate,
            GameService gameService,
            RecordedGamePlayers recordedGamePlayers,
            HiddenUsers hiddenUsers,
            GameActions gameActions) {
        this.teamInstanceRepository = teamInstanceRepository;
        this.individualParticipantRepository = individualParticipantRepository;
        this.gameRepository = gameRepository;
        this.playgroundUserRepository = playgroundUserRepository;
        this.permissionService = permissionService;
        this.gameMetadataService = gameMetadataService;
        this.participantMetadataService = participantMetadataService;
        this.gameOwnershipResolver = gameOwnershipResolver;
        this.gameEventPublisher = gameEventPublisher;
        this.gameInviteeResolver = gameInviteeResolver;
        this.guestParticipantRepository = guestParticipantRepository;
        this.gamePermissionPrincipals = gamePermissionPrincipals;
        this.gameWriteGate = gameWriteGate;
        this.gameService = gameService;
        this.recordedGamePlayers = recordedGamePlayers;
        this.hiddenUsers = hiddenUsers;
        this.gameActions = gameActions;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<TeamInstance> getTeamInstance(Long id, PlaygroundPrincipal principal) {
        return teamInstanceRepository.findById(id);
    }

    @Override
    @Transactional(readOnly = true)
    public TeamInstance getTeamInstanceStrict(Long id, PlaygroundPrincipal principal) throws ResourceNotFoundException {
        return teamInstanceRepository
                .findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(TEAM_INSTANCE_RESOURCE_NAME, "id", id));
    }

    @Override
    @Transactional(readOnly = true)
    public IndividualParticipant getIndividualParticipantStrict(Long id, PlaygroundPrincipal principal)
            throws ResourceNotFoundException {
        return individualParticipantRepository
                .findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(INDIVIDUAL_PARTICIPANT_RESOURCE_NAME, "id", id));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, Boolean> areUsersInGame(Set<Long> userIds, Long gameId, PlaygroundPrincipal principal) {
        Set<Long> teamUserIds = teamInstanceRepository.findUserIdsInGame(gameId, userIds);
        Set<Long> individualUserIds = individualParticipantRepository.findUserIdsInGame(gameId, userIds);

        Set<Long> presentUserIds = new HashSet<>(teamUserIds);
        presentUserIds.addAll(individualUserIds);

        return userIds.stream().collect(Collectors.toMap(Function.identity(), presentUserIds::contains));
    }

    @Override
    @Transactional
    public IndividualParticipant createIndividualParticipant(
            CreateIndividualParticipantRequest request, PlaygroundPrincipal principal) {
        GameParentLock parentLock = gameWriteGate.lockParentsOf(List.of(request.getGameId()));
        Game game = requireIndividualParticipationGame(request.getGameId());
        parentLock.requireCovers(game);

        Long userId = request.getUserId();
        if (!playgroundUserRepository.existsById(userId)) {
            throw new ResourceNotFoundException("user", "id", userId);
        }

        requireMayAdd(userId, GameQuestion.ofGame(game.getId(), Action.JOIN), game, parentLock, principal);

        IndividualParticipant individualParticipant = new IndividualParticipant();
        individualParticipant.setUserId(userId);
        return saveIndividualParticipant(game, individualParticipant);
    }

    @Override
    @Transactional
    public IndividualParticipant createGuestParticipant(
            Long gameId, String displayName, Long addedByUserId, GuestSource source, PlaygroundPrincipal principal) {
        Game game = requireIndividualParticipationGame(gameId);
        assertCanManageGuests(GameAuthScope.of(game), gameOwnershipResolver.resolve(gameId), principal);

        GuestParticipant guest = guestParticipantRepository.save(newGuest(displayName, addedByUserId, source));
        IndividualParticipant individualParticipant = new IndividualParticipant();
        individualParticipant.setGuestParticipantId(guest.getId());
        return saveIndividualParticipant(game, individualParticipant);
    }

    private Game requireIndividualParticipationGame(Long gameId) {
        Game game =
                gameRepository.findById(gameId).orElseThrow(() -> new ResourceNotFoundException("game", "id", gameId));
        if (ParticipationType.INDIVIDUAL
                != gameMetadataService.getGameMetadata(game).getParticipationType()) {
            throw new InvalidRequestException();
        }
        return game;
    }

    private IndividualParticipant saveIndividualParticipant(Game game, IndividualParticipant participant) {
        participant.setGame(game);
        IndividualParticipant saved = individualParticipantRepository.save(participant);
        participantMetadataService.createIndividualMetadata(saved);
        gameEventPublisher.publishAfterCommit(new GameParticipantAddedEvent(
                game.getId(), Instant.now(), saved.getId(), ParticipationType.INDIVIDUAL));
        return saved;
    }

    @Override
    @Transactional
    public TeamInstance addGuestToTeamInstance(Long teamInstanceId, String displayName, PlaygroundPrincipal principal) {
        Long gameId = teamInstanceRepository
                .findGameIdById(teamInstanceId)
                .orElseThrow(() -> new ResourceNotFoundException(TEAM_INSTANCE_RESOURCE_NAME, "id", teamInstanceId));
        UnlockedGameAccess unlocked = unlockedGameAccess(gameId)
                .orElseThrow(() -> new ResourceNotFoundException(TEAM_INSTANCE_RESOURCE_NAME, "id", teamInstanceId));
        assertCanManageGuests(unlocked.scope(), unlocked.ownership(), principal);
        GameParentLock parentLock = gameWriteGate.lockParentsOf(List.of(gameId));
        lockGame(parentLock);
        TeamInstance teamInstance = teamInstanceRepository
                .findWithLockById(teamInstanceId)
                .orElseThrow(() -> new ResourceNotFoundException(TEAM_INSTANCE_RESOURCE_NAME, "id", teamInstanceId));
        Game game = teamInstance.getGame();
        parentLock.requireCovers(game);
        assertCanManageGuests(GameAuthScope.of(game), gameOwnershipResolver.resolve(gameId), principal);
        parentLock.requireWritable(game.getId(), GameWriteKind.ROSTER);
        if (game.isRecorded()) {
            requirePlaceForOneMore(teamInstance);
        }

        GuestParticipant guest =
                guestParticipantRepository.save(newGuest(displayName, principal.id(), GuestSource.ORGANIZER));
        teamInstance.getGuests().add(guest);
        teamInstanceRepository.save(teamInstance);

        gameEventPublisher.publishAfterCommit(new TeamRosterUpdatedEvent(game.getId(), Instant.now(), teamInstanceId));
        return getTeamInstanceStrict(teamInstanceId, principal);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, List<GuestParticipant>> getGuestsInTeamInstances(Set<Long> teamInstanceIds) {
        Map<Long, List<GuestParticipant>> guestsByTeamInstanceId = new HashMap<>();
        for (TeamInstance teamInstance : teamInstanceRepository.findWithGuestsByIdIn(teamInstanceIds)) {
            guestsByTeamInstanceId.put(teamInstance.getId(), new ArrayList<>(teamInstance.getGuests()));
        }
        return guestsByTeamInstanceId;
    }

    @Override
    @Transactional(readOnly = true)
    public List<GuestParticipant> getGuestParticipants(Set<Long> guestParticipantIds) {
        return guestParticipantRepository.findAllById(guestParticipantIds);
    }

    private void requirePlaceForOneMore(TeamInstance team) {
        int players = team.getRoster().size() + team.getGuests().size();
        if (!ParticipationRule.of(gameMetadataService.getGameMetadata(team.getGame()))
                .allowsTeamOf(players + 1)) {
            throw new FullException();
        }
    }

    private void assertCanManageGuests(
            GameAuthScope game, GameOwnershipResolver.GameOwnership ownership, PlaygroundPrincipal principal) {
        RosterCheck check = new RosterCheck(
                game.gameId(),
                ResourceAttributeEnrichers.withGameScope(
                        ResourceAttributeEnrichers.gameOwnership(ownership.ownerId(), ownership.editorIds()),
                        game.groupId(),
                        game.leagueId()));
        authorizeChecks(
                GAME_RESOURCE_NAME,
                PlaygroundResourceAction.UPDATE,
                List.of(check),
                actionDenied(PlaygroundResourceAction.UPDATE, GAME_RESOURCE_NAME),
                principal);
    }

    private static GuestParticipant newGuest(String displayName, Long addedByUserId, GuestSource source) {
        if (displayName == null || displayName.isBlank()) {
            throw new InputNotAcceptedException();
        }
        String name = displayName.strip();
        if (name.length() > GuestParticipant.MAX_DISPLAY_NAME_LENGTH) {
            throw new SizeException();
        }
        GuestParticipant guest = new GuestParticipant();
        guest.setDisplayName(name);
        guest.setAddedByUserId(addedByUserId);
        guest.setSource(source);
        return guest;
    }

    @Override
    @Transactional
    public TeamInstance createTeamInstance(CreateTeamInstanceRequest request, PlaygroundPrincipal principal) {
        GameParentLock parentLock = gameWriteGate.lockParentsOf(List.of(request.getGameId()));
        Game game = gameRepository
                .findById(request.getGameId())
                .orElseThrow(() -> new ResourceNotFoundException("game", "id", request.getGameId()));
        parentLock.requireCovers(game);

        gameActions.require(
                Set.of(GameQuestion.ofGame(game.getId(), Action.ADD_PARTICIPANTS)), game, parentLock, principal);

        TeamInstance teamInstanceToSave = createTeamInstanceFromRequest(request, game);
        TeamInstance saved = teamInstanceRepository.save(teamInstanceToSave);
        participantMetadataService.createTeamMetadata(saved);
        gameEventPublisher.publishAfterCommit(
                new GameParticipantAddedEvent(game.getId(), Instant.now(), saved.getId(), ParticipationType.TEAM));
        return saved;
    }

    private TeamInstance createTeamInstanceFromRequest(CreateTeamInstanceRequest request, Game game) {
        GameMetadataEntity metadata = gameMetadataService.getGameMetadata(game);
        if (ParticipationType.TEAM != metadata.getParticipationType()) {
            throw new InvalidRequestException();
        }

        Set<Long> rosterUserIds = Objects.requireNonNullElse(request.getUserIds(), Collections.emptySet());
        TeamInstance teamInstance = new TeamInstance();
        teamInstance.setName(request.getName());
        teamInstance.setDescription(request.getDescription());
        teamInstance.setRoster(rosterUserIds.stream()
                .map(playgroundUserRepository::getReferenceById)
                .collect(Collectors.toSet()));
        teamInstance.setGame(game);
        teamInstance.setSourceTeamId(request.getSourceTeamId());
        teamInstance.setColor(request.getColor());
        teamInstance.setRequestId(request.getRequestId());
        return teamInstance;
    }

    @Override
    @Transactional
    public Optional<IndividualParticipant> deleteIndividualParticipant(Long id, PlaygroundPrincipal principal) {
        Optional<RosterCheck> unlockedCheck = participantDeleteCheck(id);
        if (unlockedCheck.isEmpty()) {
            return Optional.empty();
        }
        authorizeChecks(
                INDIVIDUAL_PARTICIPANT_RESOURCE_NAME,
                PlaygroundResourceAction.DELETE,
                List.of(unlockedCheck.get()),
                actionDenied(PlaygroundResourceAction.DELETE, INDIVIDUAL_PARTICIPANT_RESOURCE_NAME),
                principal);
        GameParentLock parentLock =
                gameWriteGate.lockParentsOf(individualParticipantRepository.findGameIdsByIdIn(List.of(id)));
        lockGame(parentLock);
        Optional<IndividualParticipant> participantOptional = individualParticipantRepository.findWithLockById(id);
        if (participantOptional.isEmpty()) {
            return participantOptional;
        }
        IndividualParticipant participant = participantOptional.get();
        Game game = participant.getGame();
        parentLock.requireCovers(game);
        Long userId = participant.getUserId();

        if (principal.id().equals(userId)) {
            requireMayLeave(game, parentLock, principal);
        } else {
            var ownership = gameOwnershipResolver.resolve(game.getId());
            var invitees = gameInviteeResolver.resolve(game.getId());
            canUserPerformActionStrict(
                    permissionService,
                    gamePermissionPrincipals.build(principal),
                    INDIVIDUAL_PARTICIPANT_RESOURCE_NAME,
                    participant,
                    PlaygroundResourceAction.DELETE,
                    individualParticipantEnricher(game, ownership, userId, invitees));
            parentLock.requireWritable(game.getId(), GameWriteKind.ROSTER);
        }
        Set<Long> before = accountsBefore(game);

        Long deletedParticipantId = participant.getId();
        if (vacatesOnRemoval(participant, principal)) {
            vacate(participant);
        } else {
            individualParticipantRepository.delete(participant);
        }
        recordLeaves(game, before, principal);

        gameEventPublisher.publishAfterCommit(
                new GameParticipantRemovedEvent(game.getId(), Instant.now(), deletedParticipantId));
        return participantOptional;
    }

    private static boolean vacatesOnRemoval(IndividualParticipant participant, PlaygroundPrincipal principal) {
        return participant.getGame().isRecorded() && principal.id().equals(participant.getUserId());
    }

    private void vacate(IndividualParticipant participant) {
        participant.setUserId(null);
        participant.setVacatedAt(Instant.now());
        individualParticipantRepository.save(participant);
    }

    @Override
    @Transactional
    public Optional<TeamInstance> deleteTeamInstance(Long id, PlaygroundPrincipal principal) {
        Optional<RosterCheck> unlockedCheck = teamDeleteCheck(id);
        if (unlockedCheck.isEmpty()) {
            return Optional.empty();
        }
        authorizeChecks(
                TEAM_INSTANCE_RESOURCE_NAME,
                PlaygroundResourceAction.DELETE,
                List.of(unlockedCheck.get()),
                actionDenied(PlaygroundResourceAction.DELETE, TEAM_INSTANCE_RESOURCE_NAME),
                principal);
        GameParentLock parentLock = gameWriteGate.lockParentsOf(teamInstanceRepository.findGameIdsByIdIn(List.of(id)));
        lockGame(parentLock);
        Optional<TeamInstance> teamInstanceOpt = teamInstanceRepository.findWithLockById(id);
        if (teamInstanceOpt.isEmpty()) {
            return Optional.empty();
        }
        TeamInstance teamInstance = teamInstanceOpt.get();
        Game game = teamInstance.getGame();
        parentLock.requireCovers(game);

        var ownership = gameOwnershipResolver.resolve(game.getId());
        var invitees = gameInviteeResolver.resolve(game.getId());
        canUserPerformActionStrict(
                permissionService,
                gamePermissionPrincipals.build(principal),
                TEAM_INSTANCE_RESOURCE_NAME,
                teamInstance,
                PlaygroundResourceAction.DELETE,
                teamInstanceEnricher(game, ownership, invitees));
        parentLock.requireWritable(game.getId(), GameWriteKind.ROSTER);
        if (game.getGameStatus() == GameStatus.FORFEITED) {
            throw new WrongStateException();
        }
        Set<Long> before = accountsBefore(game);

        gameEventPublisher.publishAfterCommit(
                new GameParticipantRemovedEvent(game.getId(), Instant.now(), teamInstance.getId()));
        teamInstanceRepository.deleteById(id);
        recordLeaves(game, before, principal);
        return Optional.of(teamInstance);
    }

    @Override
    @Transactional(readOnly = true)
    public Window<TeamInstance> getTeamInstancesByGameId(
            Long gameId, Scrollable scrollable, PlaygroundPrincipal principal) {
        return teamInstanceRepository.findByGame_Id(
                gameId, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional(readOnly = true)
    public Window<IndividualParticipant> getIndividualParticipantsByGameId(
            Long gameId, Scrollable scrollable, PlaygroundPrincipal principal) {
        return individualParticipantRepository.findByGame_Id(
                gameId, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, List<PlaygroundUser>> getRosterInTeamInstances(
            Set<Long> teamInstanceIds, PlaygroundPrincipal principal) {
        var s = Scrollable.ofSize(teamInstanceIds.size());
        return teamInstanceRepository.findAllByIdIn(teamInstanceIds, s.position(), s.limit(), s.sort()).stream()
                .collect(Collectors.toMap(
                        TeamInstance::getId, teamInstance -> new ArrayList<>(teamInstance.getRoster())));
    }

    @Override
    @Transactional
    public TeamInstance addUserToTeamInstance(Long teamInstanceId, Long userId, PlaygroundPrincipal principal) {
        LockedTeam locked = lockTeam(teamInstanceId);
        if (teamInstanceRepository.existsByIdAndRoster_Id(teamInstanceId, userId)) {
            return locked.team();
        }
        Game game = locked.team().getGame();
        requireMayAdd(
                userId,
                GameQuestion.ofTeam(game.getId(), teamInstanceId, Action.JOIN),
                game,
                locked.parentLock(),
                principal);
        validateUserExists(userId);

        teamInstanceRepository.addUserToTeamInstance(teamInstanceId, userId);

        gameEventPublisher.publishAfterCommit(new TeamRosterUpdatedEvent(game.getId(), Instant.now(), teamInstanceId));
        return getTeamInstanceStrict(teamInstanceId, principal);
    }

    @Override
    @Transactional
    public TeamInstance removeUserFromTeamInstance(Long teamInstanceId, Long userId, PlaygroundPrincipal principal) {
        authorizeRemovalUnlocked(teamInstanceId, List.of(userId), principal);
        TeamInstance teamInstance = lockTeamForRemoval(teamInstanceId, List.of(userId), principal);
        return removeLocked(teamInstance, userId, principal);
    }

    @Override
    @Transactional
    public TeamInstance removeHiddenUserFromTeamInstance(
            Long teamInstanceId, String hiddenUserId, PlaygroundPrincipal principal) {
        authorizeRemovalUnlocked(teamInstanceId, List.of(), principal);
        TeamInstance teamInstance = lockTeamForRemoval(teamInstanceId, List.of(), principal);
        Long userId = hiddenUsers
                .accountFor(hiddenUserId, teamInstance.getGame().getId(), savedRosterUserIds(teamInstanceId), principal)
                .orElseThrow(() -> new ResourceNotFoundException("user", "id", hiddenUserId));
        return removeLocked(teamInstance, userId, principal);
    }

    private List<Long> savedRosterUserIds(Long teamInstanceId) {
        return teamInstanceRepository.findRosterRowsByIdIn(List.of(teamInstanceId)).stream()
                .map(TeamRosterRow::getUserId)
                .filter(Objects::nonNull)
                .toList();
    }

    private TeamInstance removeLocked(TeamInstance locked, Long userId, PlaygroundPrincipal principal) {
        Long teamInstanceId = locked.getId();
        Game game = locked.getGame();
        Set<Long> before = accountsBefore(game);

        teamInstanceRepository.removeUserFromTeamInstance(teamInstanceId, userId);
        recordLeaves(game, before, principal);

        gameEventPublisher.publishAfterCommit(new TeamRosterUpdatedEvent(game.getId(), Instant.now(), teamInstanceId));
        return getTeamInstanceStrict(teamInstanceId, principal);
    }

    @Override
    @Transactional
    public TeamInstance removeUsersFromTeamInstance(
            Long teamInstanceId, Set<Long> userIds, PlaygroundPrincipal principal) {
        if (CollectionUtils.isEmpty(userIds)) {
            TeamInstance teamInstance = getTeamInstanceStrict(teamInstanceId, principal);
            if (!gameService.isReadable(teamInstance.getGame(), principal)) {
                throw new AccessDeniedException(removalDenied());
            }
            return teamInstance;
        }

        authorizeRemovalUnlocked(teamInstanceId, userIds, principal);
        TeamInstance teamInstance = lockTeamForRemoval(teamInstanceId, userIds, principal);
        Game game = teamInstance.getGame();
        Set<Long> before = accountsBefore(game);

        teamInstanceRepository.removeUsersFromTeamInstance(teamInstanceId, userIds);
        recordLeaves(game, before, principal);

        gameEventPublisher.publishAfterCommit(new TeamRosterUpdatedEvent(game.getId(), Instant.now(), teamInstanceId));
        return getTeamInstanceStrict(teamInstanceId, principal);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, List<Long>> getSelfRemovedUserIds(Collection<Long> gameIds, PlaygroundPrincipal principal) {
        return recordedGamePlayers.selfRemovedVisibleTo(gameIds, principal != null ? principal.id() : null);
    }

    private void validateUserExists(Long userId) {
        if (!playgroundUserRepository.existsById(userId)) {
            throw new ResourceNotFoundException("user", "id", userId);
        }
    }

    private record LockedTeam(TeamInstance team, GameParentLock parentLock) {}

    private LockedTeam lockTeam(Long teamInstanceId) {
        Long gameId = teamInstanceRepository
                .findGameIdById(teamInstanceId)
                .orElseThrow(() -> new ResourceNotFoundException(TEAM_INSTANCE_RESOURCE_NAME, "id", teamInstanceId));
        GameParentLock parentLock = gameWriteGate.lockParentsOf(List.of(gameId));
        lockGame(parentLock);
        TeamInstance teamInstance = teamInstanceRepository
                .findWithLockById(teamInstanceId)
                .orElseThrow(() -> new ResourceNotFoundException(TEAM_INSTANCE_RESOURCE_NAME, "id", teamInstanceId));
        parentLock.requireCovers(teamInstance.getGame());
        return new LockedTeam(teamInstance, parentLock);
    }

    private TeamInstance lockTeamForRemoval(
            Long teamInstanceId, Collection<Long> targetUserIds, PlaygroundPrincipal principal) {
        LockedTeam locked = lockTeam(teamInstanceId);
        TeamInstance teamInstance = locked.team();
        Game game = teamInstance.getGame();
        if (Set.of(principal.id()).equals(Set.copyOf(targetUserIds))) {
            requireMayLeave(game, locked.parentLock(), principal);
            return teamInstance;
        }

        var ownership = gameOwnershipResolver.resolve(game.getId());
        var invitees = gameInviteeResolver.resolve(game.getId());
        List<Long> rosterUserIds =
                teamInstance.getRoster().stream().map(PlaygroundUser::getId).toList();
        RosterResources.assertAllPermitted(
                permissionService,
                gamePermissionPrincipals.build(principal),
                TEAM_INSTANCE_RESOURCE_NAME,
                PlaygroundResourceAction.REMOVE_USER,
                RosterResources.teamInstancePerTarget(
                        teamInstanceId, GameAuthScope.of(game), ownership, invitees, rosterUserIds, targetUserIds),
                removalDenied());
        locked.parentLock().requireWritable(game.getId(), GameWriteKind.ROSTER);
        return teamInstance;
    }

    private void requireMayAdd(
            Long userId, GameQuestion joining, Game game, GameParentLock parentLock, PlaygroundPrincipal principal) {
        GameQuestion adding = GameQuestion.ofGame(game.getId(), Action.ADD_PARTICIPANTS);
        Set<GameQuestion> anyOf = userId.equals(principal.id()) ? Set.of(joining, adding) : Set.of(adding);
        gameActions.require(anyOf, game, parentLock, principal);
    }

    private void requireMayLeave(Game game, GameParentLock parentLock, PlaygroundPrincipal principal) {
        Set<GameQuestion> anyOf = Set.of(
                GameQuestion.ofGame(game.getId(), Action.LEAVE),
                GameQuestion.ofGame(game.getId(), Action.ADD_PARTICIPANTS));
        gameActions.require(anyOf, game, parentLock, principal);
    }

    private void lockGame(GameParentLock parentLock) {
        parentLock.parentsByGameId().keySet().forEach(gameRepository::findWithLockById);
    }

    private Set<Long> accountsBefore(Game game) {
        return game.isRecorded() ? recordedGamePlayers.accountsOn(game.getId()) : Set.of();
    }

    private void recordLeaves(Game game, Set<Long> before, PlaygroundPrincipal principal) {
        if (!game.isRecorded()) {
            return;
        }
        teamInstanceRepository.flush();
        Set<Long> left = new HashSet<>(before);
        left.removeAll(recordedGamePlayers.accountsOn(game.getId()));
        if (!left.isEmpty()) {
            recordedGamePlayers.left(game, left, principal.id());
        }
    }

    private void authorizeRemovalUnlocked(
            Long teamInstanceId, Collection<Long> targetUserIds, PlaygroundPrincipal principal) {
        List<TeamRosterRow> rows = teamInstanceRepository.findRosterRowsByIdIn(List.of(teamInstanceId));
        UnlockedGameAccess game = rows.stream()
                .findFirst()
                .map(TeamRosterRow::getGameId)
                .flatMap(this::unlockedGameAccess)
                .orElseThrow(() -> new ResourceNotFoundException(TEAM_INSTANCE_RESOURCE_NAME, "id", teamInstanceId));
        List<Long> rosterUserIds = rows.stream()
                .map(TeamRosterRow::getUserId)
                .filter(Objects::nonNull)
                .toList();
        authorizeChecks(
                TEAM_INSTANCE_RESOURCE_NAME,
                PlaygroundResourceAction.REMOVE_USER,
                RosterResources.teamInstancePerTarget(
                        teamInstanceId, game.scope(), game.ownership(), game.invitees(), rosterUserIds, targetUserIds),
                removalDenied(),
                principal);
    }

    private Optional<RosterCheck> participantDeleteCheck(Long id) {
        return individualParticipantRepository.findAuthRowsByIdIn(List.of(id)).stream()
                .findFirst()
                .flatMap(row -> unlockedGameAccess(row.getGameId())
                        .map(game -> new RosterCheck(
                                id,
                                RosterResources.individualParticipant(
                                        game.scope(), game.ownership(), game.invitees(), row.getUserId()))));
    }

    private Optional<RosterCheck> teamDeleteCheck(Long id) {
        return teamInstanceRepository
                .findGameIdById(id)
                .flatMap(this::unlockedGameAccess)
                .map(game -> new RosterCheck(
                        id, RosterResources.teamInstance(game.scope(), game.ownership(), game.invitees(), null, null)));
    }

    private void authorizeChecks(
            String kind,
            PlaygroundResourceAction action,
            List<RosterCheck> checks,
            String denyMessage,
            PlaygroundPrincipal principal) {
        RosterResources.assertAllPermitted(
                permissionService, gamePermissionPrincipals.build(principal), kind, action, checks, denyMessage);
    }

    private Optional<UnlockedGameAccess> unlockedGameAccess(Long gameId) {
        return gameRepository.findAuthRowsByIdIn(List.of(gameId)).stream()
                .findFirst()
                .flatMap(row -> {
                    var invitees = gameInviteeResolver.resolve(gameId);
                    var ownership = gameOwnershipResolver.resolve(gameId);
                    return ownership.ownerId() == null
                            ? Optional.empty()
                            : Optional.of(new UnlockedGameAccess(GameAuthScope.of(row), ownership, invitees));
                });
    }

    private record UnlockedGameAccess(
            GameAuthScope scope,
            GameOwnershipResolver.GameOwnership ownership,
            GameInviteeResolver.GameInvitees invitees) {}

    private static String removalDenied() {
        return actionDenied(PlaygroundResourceAction.REMOVE_USER, TEAM_INSTANCE_RESOURCE_NAME);
    }

    private static String actionDenied(PlaygroundResourceAction action, String kind) {
        return "User cannot " + action + " on " + kind;
    }

    private ResourceAttributeEnricher teamInstanceEnricher(
            Game game, GameOwnershipResolver.GameOwnership ownership, GameInviteeResolver.GameInvitees invitees) {
        return RosterResources.teamInstance(GameAuthScope.of(game), ownership, invitees, null, null);
    }

    private ResourceAttributeEnricher individualParticipantEnricher(
            Game game,
            GameOwnershipResolver.GameOwnership ownership,
            Long participantUserId,
            GameInviteeResolver.GameInvitees invitees) {
        return RosterResources.individualParticipant(GameAuthScope.of(game), ownership, invitees, participantUserId);
    }
}
