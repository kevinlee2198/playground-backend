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
import com.wilton.playground.core.domain.GameAthlete;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.repository.GameAthleteRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.repository.SideAccountRow;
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
import com.wilton.playground.core.service.dto.AddAthleteRequest;
import com.wilton.playground.core.service.dto.CreateTeamInstanceRequest;
import com.wilton.playground.core.service.impl.RosterResources.RosterCheck;
import com.wilton.playground.user.domain.Person;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.PersonDisplay;
import com.wilton.playground.user.service.PersonService;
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
    private final GameAthleteRepository gameAthleteRepository;
    private final GameAthleteAdder gameAthleteAdder;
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
    private final RecordedGameAthletes recordedGameAthletes;
    private final PersonDisplay personDisplay;
    private final GameActions gameActions;

    @Autowired
    GameParticipantServiceImpl(
            GameSideRepository gameSideRepository,
            GameAthleteRepository gameAthleteRepository,
            GameAthleteAdder gameAthleteAdder,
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
            RecordedGameAthletes recordedGameAthletes,
            PersonDisplay personDisplay,
            GameActions gameActions) {
        this.gameSideRepository = gameSideRepository;
        this.gameAthleteRepository = gameAthleteRepository;
        this.gameAthleteAdder = gameAthleteAdder;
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
        this.recordedGameAthletes = recordedGameAthletes;
        this.personDisplay = personDisplay;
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
        Set<Long> presentUserIds = gameAthleteRepository.findUserIdsInGame(gameId, userIds);
        return userIds.stream().collect(Collectors.toMap(Function.identity(), presentUserIds::contains));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public GameSide createIndividualParticipant(LockedGame locked, Long userId, PlaygroundPrincipal principal) {
        Game game = locked.game();
        validateUserExists(userId);
        requireMayAdd(userId, GameQuestion.ofGame(game.getId(), Action.JOIN), locked, principal);

        return saveNewSide(newSide(game), Set.of(userId));
    }

    private GameSide newSide(Game game) {
        GameSide side = new GameSide();
        side.setGame(game);
        side.setSideNumber(gameSideRepository.nextSideNumber(game.getId()));
        return side;
    }

    private GameSide saveNewSide(GameSide side, Set<Long> userIds) {
        GameSide saved = gameSideRepository.save(side);
        gameAthleteAdder.addAccounts(saved, userIds);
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

        gameAthleteAdder.add(teamInstance, List.of(personService.addGuest(displayName, principal.id())));

        gameEventPublisher.pushGameChanged(game.getId());
        return getSideStrict(teamInstanceId);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, List<Person>> getGuestsBySideId(Set<Long> sideIds) {
        return gameAthleteRepository.findBySide_IdInAndPerson_UserIdIsNullOrderByIdAsc(sideIds).stream()
                .collect(Collectors.groupingBy(
                        player -> player.getSide().getId(),
                        Collectors.mapping(GameAthlete::getPerson, Collectors.toList())));
    }

    private void requirePlaceForOneMore(GameSide team) {
        long players = gameAthleteRepository.countBySide_Id(team.getId());
        if (!ruleOf(team.getGame()).allowsTeamOf(players + 1)) {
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

        GameSide teamInstance = newSide(game);
        teamInstance.setName(request.getName());
        teamInstance.setDescription(request.getDescription());
        teamInstance.setLeagueTeamId(request.getLeagueTeamId());
        teamInstance.setColor(request.getColor());
        teamInstance.setRequestId(request.getRequestId());
        return saveNewSide(teamInstance, Objects.requireNonNullElse(request.getUserIds(), Collections.emptySet()));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public GameSide addAthlete(LockedGame locked, AddAthleteRequest request, PlaygroundPrincipal principal) {
        Game game = locked.game();
        requireMayAdd(
                request.userId(), new GameQuestion(game.getId(), request.sideId(), Action.JOIN), locked, principal);

        GameSide side = request.sideId() == null ? singlesSide(game) : sideWithRoom(request.sideId(), game);
        Person person = request.userId() == null
                ? personService.addGuest(request.guestName(), principal.id())
                : personService.getOwnPersons(List.of(request.userId())).getFirst();
        gameAthleteAdder.add(side, person, request.requestId());

        gameEventPublisher.pushGameChanged(game.getId());
        return side;
    }

    private GameSide singlesSide(Game game) {
        if (!ParticipationRule.allowsSidesOf(gameSideRepository.countByGame_Id(game.getId()) + 1)) {
            throw new FullException();
        }
        return gameSideRepository.save(newSide(game));
    }

    private GameSide sideWithRoom(Long sideId, Game game) {
        GameSide side = gameSideRepository
                .findWithLockByIdAndGame_Id(sideId, game.getId())
                .orElseThrow(() -> sideNotFound(sideId));
        if (!ruleOf(game).allowsTeamOf(gameAthleteRepository.countBySide_Id(sideId) + 1)) {
            throw new FullException();
        }
        return side;
    }

    @Override
    @Transactional
    public void removeAthletes(Long gameId, Set<Long> athleteIds, PlaygroundPrincipal principal) {
        UnlockedGameAccess unlocked = unlockedGameAccess(gameId).orElseThrow(() -> gameNotFound(gameId));
        List<SideRosterRow> unlockedPlaces = gameAthleteRepository.findRosterRowsByIdIn(athleteIds);
        RosterCheck unlockedCheck = areOwnPlaces(unlockedPlaces, gameId, athleteIds, principal)
                ? leaving(unlocked, principal)
                : organizing(unlocked);
        authorizeSide(PlaygroundResourceAction.REMOVE_USER, List.of(unlockedCheck), principal);

        LockedGame locked = gameWriteGate.lockForWrite(gameId).orElseThrow(() -> gameNotFound(gameId));
        Game game = locked.game();
        List<SideRosterRow> places = gameAthleteRepository.findRosterRowsByIdIn(athleteIds);
        if (areOwnPlaces(places, gameId, athleteIds, principal)) {
            requireMayLeave(locked, principal);
        } else {
            authorizeSide(PlaygroundResourceAction.REMOVE_USER, List.of(organizing(accessTo(game))), principal);
            locked.requireWritable(GameWriteKind.ROSTER);
            if (places.stream().anyMatch(place -> !place.getGameId().equals(gameId))) {
                throw new ResourceNotFoundException("game-athlete", "id", athleteIds);
            }
        }
        if (places.isEmpty()) {
            return;
        }
        Set<Long> before = accountsBefore(game);

        remove(places, game, principal);
        recordLeaves(game, before, principal);

        gameEventPublisher.pushGameChanged(gameId);
    }

    private static boolean areOwnPlaces(
            List<SideRosterRow> places, Long gameId, Set<Long> athleteIds, PlaygroundPrincipal principal) {
        return !places.isEmpty()
                && places.size() == athleteIds.size()
                && places.stream()
                        .allMatch(place -> place.getGameId().equals(gameId)
                                && principal.id().equals(place.getUserId()));
    }

    private void remove(List<SideRosterRow> places, Game game, PlaygroundPrincipal principal) {
        boolean singles = ruleOf(game).isSingles();
        Set<Long> sideIds = new HashSet<>();
        Set<Long> athleteIds = new HashSet<>();
        for (SideRosterRow place : places) {
            boolean leavesRecordedGame = game.isRecorded() && principal.id().equals(place.getUserId());
            if (singles && !leavesRecordedGame) {
                sideIds.add(place.getSideId());
            } else {
                athleteIds.add(place.getPlayerId());
            }
        }
        gameSideRepository.deleteAllByIdInBatch(sideIds);
        gameAthleteRepository.deleteAllByIdInBatch(athleteIds);
    }

    @Override
    @Transactional
    public Long removeSide(Long id, PlaygroundPrincipal principal) {
        Long gameId = gameSideRepository.findGameIdById(id).orElseThrow(() -> sideNotFound(id));
        UnlockedGameAccess unlocked = unlockedGameAccess(gameId).orElseThrow(() -> sideNotFound(id));
        authorizeSide(PlaygroundResourceAction.DELETE, List.of(organizing(unlocked)), principal);

        LockedGame locked = gameWriteGate.lockForWrite(gameId).orElseThrow(() -> sideNotFound(id));
        GameSide side = gameSideRepository.findWithLockById(id).orElseThrow(() -> sideNotFound(id));
        Game game = locked.game();
        authorizeSide(PlaygroundResourceAction.DELETE, List.of(organizing(accessTo(game))), principal);
        locked.requireWritable(GameWriteKind.ROSTER);
        if (game.getGameStatus() == GameStatus.FORFEITED) {
            throw new WrongStateException();
        }
        Set<Long> before = accountsBefore(game);

        gameSideRepository.delete(side);
        recordLeaves(game, before, principal);

        gameEventPublisher.pushGameChanged(gameId);
        return gameId;
    }

    private static RosterCheck leaving(UnlockedGameAccess game, PlaygroundPrincipal principal) {
        return new RosterCheck(
                null, RosterResources.singlesPlace(game.scope(), game.ownership(), game.invitees(), principal.id()));
    }

    private static RosterCheck organizing(UnlockedGameAccess game) {
        return new RosterCheck(
                null, RosterResources.side(game.scope(), game.ownership(), game.invitees(), List.of(), null));
    }

    private UnlockedGameAccess accessTo(Game game) {
        return new UnlockedGameAccess(
                GameAuthScope.of(game),
                gameOwnershipResolver.resolve(game.getId()),
                gameInviteeResolver.resolve(game.getId()));
    }

    private static ResourceNotFoundException gameNotFound(Long id) {
        return new ResourceNotFoundException("game", "id", id);
    }

    private static ResourceNotFoundException sideNotFound(Long id) {
        return new ResourceNotFoundException("game-side", "id", id);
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
        List<SideRosterRow> rows = gameSideRepository.findRosterRowsByIdIn(List.of(id));
        Long userId = userIdsIn(rows).stream().findFirst().orElse(null);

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
                    removalFrom(rows),
                    RosterResources.singlesPlace(GameAuthScope.of(game), ownership, invitees, userId));
            locked.requireWritable(GameWriteKind.ROSTER);
        }
        Set<Long> before = accountsBefore(game);

        if (game.isRecorded() && principal.id().equals(userId)) {
            gameAthleteRepository.deleteBySideIdAndUserIdIn(id, Set.of(userId));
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
    public Map<Long, List<GameSide>> getSidesByGameIds(Set<Long> gameIds) {
        return gameSideRepository.findByGame_IdInOrderBySideNumberAsc(gameIds).stream()
                .collect(Collectors.groupingBy(side -> side.getGame().getId()));
    }

    @Override
    @Transactional(readOnly = true)
    public List<GameSide> getSidesByIds(Set<Long> ids) {
        return gameSideRepository.findByIdIn(ids);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, List<GameAthlete>> getAthletesBySideId(Set<Long> sideIds) {
        return gameAthleteRepository.findBySide_IdInOrderByIdAsc(sideIds).stream()
                .collect(Collectors.groupingBy(athlete -> athlete.getSide().getId()));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, List<PlaygroundUser>> getRosterBySideId(Set<Long> sideIds, PlaygroundPrincipal principal) {
        return gameAthleteRepository.findAccountsBySideIdIn(sideIds).stream()
                .collect(Collectors.groupingBy(
                        SideAccountRow::getSideId, Collectors.mapping(SideAccountRow::getUser, Collectors.toList())));
    }

    @Override
    @Transactional
    public GameSide addUserToTeamInstance(Long teamInstanceId, Long userId, PlaygroundPrincipal principal) {
        LockedSide locked = lockTeam(teamInstanceId);
        if (gameAthleteRepository.existsBySide_IdAndPerson_UserId(teamInstanceId, userId)) {
            return locked.side();
        }
        Long gameId = locked.lockedGame().game().getId();
        requireMayAdd(userId, GameQuestion.ofTeam(gameId, teamInstanceId, Action.JOIN), locked.lockedGame(), principal);
        validateUserExists(userId);

        gameAthleteAdder.addAccounts(locked.side(), Set.of(userId));

        gameEventPublisher.pushGameChanged(gameId);
        return getSideStrict(teamInstanceId);
    }

    @Override
    @Transactional
    public GameSide removeUserFromTeamInstance(Long teamInstanceId, Long userId, PlaygroundPrincipal principal) {
        return removeUsersFromTeamInstance(teamInstanceId, Set.of(userId), principal);
    }

    @Override
    @Transactional
    public GameSide removeHiddenUserFromTeamInstance(
            Long teamInstanceId, String hiddenUserId, PlaygroundPrincipal principal) {
        authorizeRemovalUnlocked(teamInstanceId, List.of(), principal);
        GameSide teamInstance = lockTeamForRemoval(teamInstanceId, List.of(), principal);
        List<Long> savedUserIds = userIdsIn(gameSideRepository.findRosterRowsByIdIn(List.of(teamInstanceId)));
        Long userId = personDisplay
                .accountFor(hiddenUserId, teamInstance.getGame().getId(), savedUserIds, principal)
                .orElseThrow(() -> new ResourceNotFoundException("user", "id", hiddenUserId));
        return removeLocked(teamInstance, Set.of(userId), principal);
    }

    private static List<Long> userIdsIn(List<SideRosterRow> rows) {
        return rows.stream()
                .map(SideRosterRow::getUserId)
                .filter(Objects::nonNull)
                .toList();
    }

    private GameSide removeLocked(GameSide locked, Set<Long> userIds, PlaygroundPrincipal principal) {
        Long teamInstanceId = locked.getId();
        Game game = locked.getGame();
        Set<Long> before = accountsBefore(game);

        gameAthleteRepository.deleteBySideIdAndUserIdIn(teamInstanceId, userIds);
        recordLeaves(game, before, principal);

        gameEventPublisher.pushGameChanged(game.getId());
        return getSideStrict(teamInstanceId);
    }

    @Override
    @Transactional
    public GameSide removeUsersFromTeamInstance(Long teamInstanceId, Set<Long> userIds, PlaygroundPrincipal principal) {
        if (CollectionUtils.isEmpty(userIds)) {
            GameSide teamInstance = getSideStrict(teamInstanceId);
            if (ruleOf(teamInstance.getGame()).isSingles()) {
                throw teamNotFound(teamInstanceId);
            }
            if (!gameService.isReadable(teamInstance.getGame(), principal)) {
                throw new AccessDeniedException(removalDenied());
            }
            return teamInstance;
        }

        authorizeRemovalUnlocked(teamInstanceId, userIds, principal);
        GameSide teamInstance = lockTeamForRemoval(teamInstanceId, userIds, principal);
        return removeLocked(teamInstance, userIds, principal);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, List<Long>> getSelfRemovedUserIds(Collection<Long> gameIds, PlaygroundPrincipal principal) {
        return recordedGameAthletes.selfRemovedVisibleTo(gameIds, SecurityUtil.signedInId(principal));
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
                .filter(lockedGame -> ruleOf(lockedGame.game()).type() == kind)
                .flatMap(lockedGame ->
                        gameSideRepository.findWithLockById(sideId).map(side -> new LockedSide(side, lockedGame)));
    }

    private ParticipationRule ruleOf(Game game) {
        return ParticipationRule.of(gameMetadataService.getGameMetadata(game));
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
        List<Long> rosterUserIds = userIdsIn(gameSideRepository.findRosterRowsByIdIn(List.of(teamInstanceId)));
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
        Set<GameQuestion> anyOf = principal.id().equals(userId) ? Set.of(joining, adding) : Set.of(adding);
        gameActions.require(anyOf, locked, principal);
    }

    private void requireMayLeave(LockedGame locked, PlaygroundPrincipal principal) {
        Long gameId = locked.game().getId();
        Set<GameQuestion> anyOf =
                Set.of(GameQuestion.ofGame(gameId, Action.LEAVE), GameQuestion.ofGame(gameId, Action.ADD_PARTICIPANTS));
        gameActions.require(anyOf, locked, principal);
    }

    private Set<Long> accountsBefore(Game game) {
        return game.isRecorded() ? gameAthleteRepository.findUserIdsByGameId(game.getId()) : Set.of();
    }

    private void recordLeaves(Game game, Set<Long> before, PlaygroundPrincipal principal) {
        if (!game.isRecorded()) {
            return;
        }
        gameSideRepository.flush();
        Set<Long> left = new HashSet<>(before);
        left.removeAll(gameAthleteRepository.findUserIdsByGameId(game.getId()));
        if (!left.isEmpty()) {
            recordedGameAthletes.left(game, left, principal.id());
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
                        removalFrom(rows),
                        new RosterCheck(
                                id,
                                RosterResources.singlesPlace(
                                        game.scope(), game.ownership(), game.invitees(), userId))));
    }

    private static PlaygroundResourceAction removalFrom(List<SideRosterRow> rows) {
        boolean emptySide = rows.stream().allMatch(row -> row.getPlayerId() == null);
        return emptySide ? PlaygroundResourceAction.DELETE : PlaygroundResourceAction.REMOVE_USER;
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
