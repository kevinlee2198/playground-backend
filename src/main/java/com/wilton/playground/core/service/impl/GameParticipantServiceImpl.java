package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;
import static com.wilton.playground.core.security.GameVisibilityAttributeMaps.GAME_RESOURCE_NAME;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.FullException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.Action;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.repository.SideRosterRow;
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
import com.wilton.playground.core.service.GameWriteKind;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.core.service.dto.CreateTeamInstanceRequest;
import com.wilton.playground.core.service.impl.RosterResources.RosterCheck;
import com.wilton.playground.user.controller.dto.HiddenUsers;
import com.wilton.playground.user.domain.Person;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.PersonService;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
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
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

@Service
class GameParticipantServiceImpl implements GameParticipantService {

    private static final String TEAM_INSTANCE_RESOURCE_NAME = "team-instance";

    private final GameSideRepository gameSideRepository;
    private final GameRepository gameRepository;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final PermissionService permissionService;
    private final GameMetadataService gameMetadataService;
    private final GameOwnershipResolver gameOwnershipResolver;
    private final GameEventPublisher gameEventPublisher;
    private final GameInviteeResolver gameInviteeResolver;
    private final PersonService personService;
    private final GamePermissionPrincipals gamePermissionPrincipals;
    private final GameWriteGate gameWriteGate;
    private final GameService gameService;
    private final RecordedGamePlayers recordedGamePlayers;
    private final HiddenUsers hiddenUsers;
    private final GameActions gameActions;

    @Autowired
    GameParticipantServiceImpl(
            GameSideRepository gameSideRepository,
            GameRepository gameRepository,
            PlaygroundUserRepository playgroundUserRepository,
            PermissionService permissionService,
            GameMetadataService gameMetadataService,
            GameOwnershipResolver gameOwnershipResolver,
            GameEventPublisher gameEventPublisher,
            GameInviteeResolver gameInviteeResolver,
            PersonService personService,
            GamePermissionPrincipals gamePermissionPrincipals,
            GameWriteGate gameWriteGate,
            GameService gameService,
            RecordedGamePlayers recordedGamePlayers,
            HiddenUsers hiddenUsers,
            GameActions gameActions) {
        this.gameSideRepository = gameSideRepository;
        this.gameRepository = gameRepository;
        this.playgroundUserRepository = playgroundUserRepository;
        this.permissionService = permissionService;
        this.gameMetadataService = gameMetadataService;
        this.gameOwnershipResolver = gameOwnershipResolver;
        this.gameEventPublisher = gameEventPublisher;
        this.gameInviteeResolver = gameInviteeResolver;
        this.personService = personService;
        this.gamePermissionPrincipals = gamePermissionPrincipals;
        this.gameWriteGate = gameWriteGate;
        this.gameService = gameService;
        this.recordedGamePlayers = recordedGamePlayers;
        this.hiddenUsers = hiddenUsers;
        this.gameActions = gameActions;
    }

    private GameSide getSideStrict(Long id) {
        return gameSideRepository.findById(id).orElseThrow(() -> teamNotFound(id));
    }

    private static ResourceNotFoundException teamNotFound(Long id) {
        return new ResourceNotFoundException(TEAM_INSTANCE_RESOURCE_NAME, "id", id);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, Boolean> areUsersInGame(Set<Long> userIds, Long gameId, PlaygroundPrincipal principal) {
        Set<Long> presentUserIds = gameSideRepository.findUserIdsInGame(gameId, userIds);
        return userIds.stream().collect(Collectors.toMap(Function.identity(), presentUserIds::contains));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public GameSide createIndividualParticipant(LockedGame locked, Long userId, PlaygroundPrincipal principal) {
        Game game = locked.game();
        validateUserExists(userId);
        requireMayAdd(userId, GameQuestion.ofGame(game.getId(), Action.JOIN), locked, principal);

        GameSide side = newSide(game);
        side.getRoster().add(playgroundUserRepository.getReferenceById(userId));
        return saveNewSide(side);
    }

    private GameSide newSide(Game game) {
        GameSide side = new GameSide();
        side.setGame(game);
        side.setSideNumber(gameSideRepository.nextSideNumber(game.getId()));
        return side;
    }

    private GameSide saveNewSide(GameSide side) {
        GameSide saved = gameSideRepository.save(side);
        gameEventPublisher.pushGameChanged(side.getGame().getId());
        return saved;
    }

    @Override
    @Transactional
    public GameSide addGuestToTeamInstance(Long teamInstanceId, String displayName, PlaygroundPrincipal principal) {
        Long gameId = gameSideRepository.findGameIdById(teamInstanceId).orElseThrow(() -> teamNotFound(teamInstanceId));
        UnlockedGameAccess unlocked = unlockedGameAccess(gameId).orElseThrow(() -> teamNotFound(teamInstanceId));
        assertCanManageGuests(unlocked.scope(), unlocked.ownership(), principal);
        LockedSide locked = findLockedSide(teamInstanceId, gameId, ParticipationType.TEAM)
                .orElseThrow(() -> teamNotFound(teamInstanceId));
        GameSide teamInstance = locked.side();
        Game game = locked.lockedGame().game();
        assertCanManageGuests(GameAuthScope.of(game), gameOwnershipResolver.resolve(gameId), principal);
        locked.lockedGame().requireWritable(GameWriteKind.ROSTER);
        if (game.isRecorded()) {
            requirePlaceForOneMore(teamInstance);
        }

        teamInstance.getGuests().add(personService.addGuest(displayName, principal.id()));
        gameSideRepository.save(teamInstance);

        gameEventPublisher.pushGameChanged(game.getId());
        return getSideStrict(teamInstanceId);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, List<Person>> getGuestsBySideId(Set<Long> sideIds) {
        return gameSideRepository.findWithGuestsByIdIn(sideIds).stream()
                .collect(Collectors.toMap(GameSide::getId, side -> new ArrayList<>(side.getGuests())));
    }

    private void requirePlaceForOneMore(GameSide team) {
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

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public GameSide createTeamInstance(
            LockedGame locked, CreateTeamInstanceRequest request, PlaygroundPrincipal principal) {
        Game game = locked.game();
        gameActions.require(Set.of(GameQuestion.ofGame(game.getId(), Action.ADD_TEAM)), locked, principal);

        Set<Long> rosterUserIds = Objects.requireNonNullElse(request.getUserIds(), Collections.emptySet());
        GameSide teamInstance = newSide(game);
        teamInstance.setName(request.getName());
        teamInstance.setDescription(request.getDescription());
        teamInstance.setRoster(rosterUserIds.stream()
                .map(playgroundUserRepository::getReferenceById)
                .collect(Collectors.toSet()));
        teamInstance.setLeagueTeamId(request.getLeagueTeamId());
        teamInstance.setColor(request.getColor());
        teamInstance.setRequestId(request.getRequestId());
        return saveNewSide(teamInstance);
    }

    @Override
    @Transactional
    public Optional<GameSide> deleteIndividualParticipant(Long id, PlaygroundPrincipal principal) {
        Optional<PlaceRemoval> unlockedRemoval = placeRemoval(id);
        if (unlockedRemoval.isEmpty()) {
            return Optional.empty();
        }
        authorizeSide(
                unlockedRemoval.get().action(), List.of(unlockedRemoval.get().check()), principal);
        Optional<LockedSide> lockedSide = findLockedSide(id, ParticipationType.INDIVIDUAL);
        if (lockedSide.isEmpty()) {
            return Optional.empty();
        }
        LockedGame locked = lockedSide.get().lockedGame();
        Game game = locked.game();
        GameSide side = lockedSide.get().side();
        Long userId =
                side.getRoster().stream().map(PlaygroundUser::getId).findFirst().orElse(null);

        if (principal.id().equals(userId)) {
            requireMayLeave(locked, principal);
        } else {
            var ownership = gameOwnershipResolver.resolve(game.getId());
            var invitees = gameInviteeResolver.resolve(game.getId());
            canUserPerformActionStrict(
                    permissionService,
                    gamePermissionPrincipals.build(principal),
                    RosterResources.GAME_SIDE,
                    side,
                    userId == null && side.getGuests().isEmpty()
                            ? PlaygroundResourceAction.DELETE
                            : PlaygroundResourceAction.REMOVE_USER,
                    RosterResources.singlesPlace(GameAuthScope.of(game), ownership, invitees, userId));
            locked.requireWritable(GameWriteKind.ROSTER);
        }
        Set<Long> before = accountsBefore(game);

        if (game.isRecorded() && principal.id().equals(userId)) {
            side.getRoster().clear();
        } else {
            gameSideRepository.delete(side);
        }
        recordLeaves(game, before, principal);

        gameEventPublisher.pushGameChanged(game.getId());
        return Optional.of(side);
    }

    @Override
    @Transactional
    public Optional<GameSide> deleteTeamInstance(Long id, PlaygroundPrincipal principal) {
        Optional<RosterCheck> unlockedCheck = teamDeleteCheck(id);
        if (unlockedCheck.isEmpty()) {
            return Optional.empty();
        }
        authorizeSide(PlaygroundResourceAction.DELETE, List.of(unlockedCheck.get()), principal);
        Optional<LockedSide> lockedTeam = findLockedSide(id, ParticipationType.TEAM);
        if (lockedTeam.isEmpty()) {
            return Optional.empty();
        }
        GameSide teamInstance = lockedTeam.get().side();
        LockedGame locked = lockedTeam.get().lockedGame();
        Game game = locked.game();

        var ownership = gameOwnershipResolver.resolve(game.getId());
        var invitees = gameInviteeResolver.resolve(game.getId());
        canUserPerformActionStrict(
                permissionService,
                gamePermissionPrincipals.build(principal),
                RosterResources.GAME_SIDE,
                teamInstance,
                PlaygroundResourceAction.DELETE,
                RosterResources.side(GameAuthScope.of(game), ownership, invitees, null, null));
        locked.requireWritable(GameWriteKind.ROSTER);
        if (game.getGameStatus() == GameStatus.FORFEITED) {
            throw new WrongStateException();
        }
        Set<Long> before = accountsBefore(game);

        gameEventPublisher.pushGameChanged(game.getId());
        gameSideRepository.deleteById(id);
        recordLeaves(game, before, principal);
        return Optional.of(teamInstance);
    }

    @Override
    @Transactional(readOnly = true)
    public Window<GameSide> getSidesByGameId(Long gameId, Scrollable scrollable, PlaygroundPrincipal principal) {
        return gameSideRepository.findByGame_Id(gameId, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, List<PlaygroundUser>> getRosterBySideId(Set<Long> sideIds, PlaygroundPrincipal principal) {
        var s = Scrollable.ofSize(sideIds.size());
        return gameSideRepository.findAllByIdIn(sideIds, s.position(), s.limit(), s.sort()).stream()
                .collect(Collectors.toMap(GameSide::getId, side -> new ArrayList<>(side.getRoster())));
    }

    @Override
    @Transactional
    public GameSide addUserToTeamInstance(Long teamInstanceId, Long userId, PlaygroundPrincipal principal) {
        LockedSide locked = lockTeam(teamInstanceId);
        if (gameSideRepository.existsByIdAndRoster_Id(teamInstanceId, userId)) {
            return locked.side();
        }
        Long gameId = locked.lockedGame().game().getId();
        requireMayAdd(userId, GameQuestion.ofTeam(gameId, teamInstanceId, Action.JOIN), locked.lockedGame(), principal);
        validateUserExists(userId);

        gameSideRepository.addUserToTeamInstance(teamInstanceId, userId);

        gameEventPublisher.pushGameChanged(gameId);
        return getSideStrict(teamInstanceId);
    }

    @Override
    @Transactional
    public GameSide removeUserFromTeamInstance(Long teamInstanceId, Long userId, PlaygroundPrincipal principal) {
        authorizeRemovalUnlocked(teamInstanceId, List.of(userId), principal);
        GameSide teamInstance = lockTeamForRemoval(teamInstanceId, List.of(userId), principal);
        return removeLocked(teamInstance, userId, principal);
    }

    @Override
    @Transactional
    public GameSide removeHiddenUserFromTeamInstance(
            Long teamInstanceId, String hiddenUserId, PlaygroundPrincipal principal) {
        authorizeRemovalUnlocked(teamInstanceId, List.of(), principal);
        GameSide teamInstance = lockTeamForRemoval(teamInstanceId, List.of(), principal);
        List<Long> savedUserIds = userIdsIn(gameSideRepository.findRosterRowsByIdIn(List.of(teamInstanceId)));
        Long userId = hiddenUsers
                .accountFor(hiddenUserId, teamInstance.getGame().getId(), savedUserIds, principal)
                .orElseThrow(() -> new ResourceNotFoundException("user", "id", hiddenUserId));
        return removeLocked(teamInstance, userId, principal);
    }

    private static List<Long> userIdsIn(List<SideRosterRow> rows) {
        return rows.stream()
                .map(SideRosterRow::getUserId)
                .filter(Objects::nonNull)
                .toList();
    }

    private GameSide removeLocked(GameSide locked, Long userId, PlaygroundPrincipal principal) {
        Long teamInstanceId = locked.getId();
        Game game = locked.getGame();
        Set<Long> before = accountsBefore(game);

        gameSideRepository.removeUserFromTeamInstance(teamInstanceId, userId);
        recordLeaves(game, before, principal);

        gameEventPublisher.pushGameChanged(game.getId());
        return getSideStrict(teamInstanceId);
    }

    @Override
    @Transactional
    public GameSide removeUsersFromTeamInstance(Long teamInstanceId, Set<Long> userIds, PlaygroundPrincipal principal) {
        if (CollectionUtils.isEmpty(userIds)) {
            GameSide teamInstance = getSideStrict(teamInstanceId);
            if (!isOfKind(ParticipationType.TEAM, teamInstance.getGame())) {
                throw teamNotFound(teamInstanceId);
            }
            if (!gameService.isReadable(teamInstance.getGame(), principal)) {
                throw new AccessDeniedException(removalDenied());
            }
            return teamInstance;
        }

        authorizeRemovalUnlocked(teamInstanceId, userIds, principal);
        GameSide teamInstance = lockTeamForRemoval(teamInstanceId, userIds, principal);
        Game game = teamInstance.getGame();
        Set<Long> before = accountsBefore(game);

        gameSideRepository.removeUsersFromTeamInstance(teamInstanceId, userIds);
        recordLeaves(game, before, principal);

        gameEventPublisher.pushGameChanged(game.getId());
        return getSideStrict(teamInstanceId);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, List<Long>> getSelfRemovedUserIds(Collection<Long> gameIds, PlaygroundPrincipal principal) {
        return recordedGamePlayers.selfRemovedVisibleTo(gameIds, SecurityUtil.signedInId(principal));
    }

    private void validateUserExists(Long userId) {
        if (!playgroundUserRepository.existsById(userId)) {
            throw new ResourceNotFoundException("user", "id", userId);
        }
    }

    private record LockedSide(GameSide side, LockedGame lockedGame) {}

    private LockedSide lockTeam(Long teamInstanceId) {
        return findLockedSide(teamInstanceId, ParticipationType.TEAM).orElseThrow(() -> teamNotFound(teamInstanceId));
    }

    private Optional<LockedSide> findLockedSide(Long sideId, ParticipationType kind) {
        return gameSideRepository.findGameIdById(sideId).flatMap(gameId -> findLockedSide(sideId, gameId, kind));
    }

    private Optional<LockedSide> findLockedSide(Long sideId, Long gameId, ParticipationType kind) {
        return gameWriteGate
                .lockForWrite(gameId)
                .filter(lockedGame -> isOfKind(kind, lockedGame.game()))
                .flatMap(lockedGame ->
                        gameSideRepository.findWithLockById(sideId).map(side -> new LockedSide(side, lockedGame)));
    }

    private boolean isOfKind(ParticipationType kind, Game game) {
        return gameMetadataService.getGameMetadata(game).getParticipationType() == kind;
    }

    private GameSide lockTeamForRemoval(
            Long teamInstanceId, Collection<Long> targetUserIds, PlaygroundPrincipal principal) {
        LockedSide locked = lockTeam(teamInstanceId);
        GameSide teamInstance = locked.side();
        Game game = locked.lockedGame().game();
        if (Set.of(principal.id()).equals(Set.copyOf(targetUserIds))) {
            requireMayLeave(locked.lockedGame(), principal);
            return teamInstance;
        }

        var ownership = gameOwnershipResolver.resolve(game.getId());
        var invitees = gameInviteeResolver.resolve(game.getId());
        List<Long> rosterUserIds =
                teamInstance.getRoster().stream().map(PlaygroundUser::getId).toList();
        authorizeSide(
                PlaygroundResourceAction.REMOVE_USER,
                RosterResources.sidePerTarget(
                        teamInstanceId, GameAuthScope.of(game), ownership, invitees, rosterUserIds, targetUserIds),
                principal);
        locked.lockedGame().requireWritable(GameWriteKind.ROSTER);
        return teamInstance;
    }

    private void requireMayAdd(Long userId, GameQuestion joining, LockedGame locked, PlaygroundPrincipal principal) {
        GameQuestion adding = GameQuestion.ofGame(locked.game().getId(), Action.ADD_PARTICIPANTS);
        Set<GameQuestion> anyOf = userId.equals(principal.id()) ? Set.of(joining, adding) : Set.of(adding);
        gameActions.require(anyOf, locked, principal);
    }

    private void requireMayLeave(LockedGame locked, PlaygroundPrincipal principal) {
        Long gameId = locked.game().getId();
        Set<GameQuestion> anyOf =
                Set.of(GameQuestion.ofGame(gameId, Action.LEAVE), GameQuestion.ofGame(gameId, Action.ADD_PARTICIPANTS));
        gameActions.require(anyOf, locked, principal);
    }

    private Set<Long> accountsBefore(Game game) {
        return game.isRecorded() ? recordedGamePlayers.accountsOn(game.getId()) : Set.of();
    }

    private void recordLeaves(Game game, Set<Long> before, PlaygroundPrincipal principal) {
        if (!game.isRecorded()) {
            return;
        }
        gameSideRepository.flush();
        Set<Long> left = new HashSet<>(before);
        left.removeAll(recordedGamePlayers.accountsOn(game.getId()));
        if (!left.isEmpty()) {
            recordedGamePlayers.left(game, left, principal.id());
        }
    }

    private void authorizeRemovalUnlocked(
            Long teamInstanceId, Collection<Long> targetUserIds, PlaygroundPrincipal principal) {
        List<SideRosterRow> rows = gameSideRepository.findRosterRowsByIdIn(List.of(teamInstanceId));
        UnlockedGameAccess game = rows.stream()
                .findFirst()
                .map(SideRosterRow::getGameId)
                .flatMap(this::unlockedGameAccess)
                .orElseThrow(() -> teamNotFound(teamInstanceId));
        List<Long> rosterUserIds = userIdsIn(rows);
        authorizeSide(
                PlaygroundResourceAction.REMOVE_USER,
                RosterResources.sidePerTarget(
                        teamInstanceId, game.scope(), game.ownership(), game.invitees(), rosterUserIds, targetUserIds),
                principal);
    }

    private record PlaceRemoval(PlaygroundResourceAction action, RosterCheck check) {}

    private Optional<PlaceRemoval> placeRemoval(Long id) {
        List<SideRosterRow> rows = gameSideRepository.findRosterRowsByIdIn(List.of(id));
        Long userId = userIdsIn(rows).stream().findFirst().orElse(null);
        return rows.stream()
                .findFirst()
                .flatMap(row -> unlockedGameAccess(row.getGameId()))
                .map(game -> new PlaceRemoval(
                        userId == null && !gameSideRepository.existsByIdAndGuestsIsNotEmpty(id)
                                ? PlaygroundResourceAction.DELETE
                                : PlaygroundResourceAction.REMOVE_USER,
                        new RosterCheck(
                                id,
                                RosterResources.singlesPlace(
                                        game.scope(), game.ownership(), game.invitees(), userId))));
    }

    private Optional<RosterCheck> teamDeleteCheck(Long id) {
        return gameSideRepository
                .findGameIdById(id)
                .flatMap(this::unlockedGameAccess)
                .map(game -> new RosterCheck(
                        id, RosterResources.side(game.scope(), game.ownership(), game.invitees(), null, null)));
    }

    private void authorizeSide(
            PlaygroundResourceAction action, List<RosterCheck> checks, PlaygroundPrincipal principal) {
        authorizeChecks(
                RosterResources.GAME_SIDE, action, checks, actionDenied(action, RosterResources.GAME_SIDE), principal);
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
        return actionDenied(PlaygroundResourceAction.REMOVE_USER, RosterResources.GAME_SIDE);
    }

    private static String actionDenied(PlaygroundResourceAction action, String kind) {
        return "User cannot " + action + " on " + kind;
    }
}
