package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.exception.FullException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.ResourceAttributeEnricher;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.Action;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameAthlete;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.repository.GameAthleteRepository;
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
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.GameWriteKind;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.core.service.dto.AddAthleteRequest;
import com.wilton.playground.core.service.dto.CreateSideRequest;
import com.wilton.playground.user.domain.Person;
import com.wilton.playground.user.service.PersonService;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class GameParticipantServiceImpl implements GameParticipantService {

    private final GameSideRepository gameSideRepository;
    private final GameAthleteRepository gameAthleteRepository;
    private final GameAthleteAdder gameAthleteAdder;
    private final GameRepository gameRepository;
    private final PermissionService permissionService;
    private final GameMetadataService gameMetadataService;
    private final GameOwnershipResolver gameOwnershipResolver;
    private final GameEventPublisher gameEventPublisher;
    private final GameInviteeResolver gameInviteeResolver;
    private final PersonService personService;
    private final GamePermissionPrincipals gamePermissionPrincipals;
    private final GameWriteGate gameWriteGate;
    private final RecordedGameAthletes recordedGameAthletes;
    private final GameActions gameActions;

    @Autowired
    GameParticipantServiceImpl(
            GameSideRepository gameSideRepository,
            GameAthleteRepository gameAthleteRepository,
            GameAthleteAdder gameAthleteAdder,
            GameRepository gameRepository,
            PermissionService permissionService,
            GameMetadataService gameMetadataService,
            GameOwnershipResolver gameOwnershipResolver,
            GameEventPublisher gameEventPublisher,
            GameInviteeResolver gameInviteeResolver,
            PersonService personService,
            GamePermissionPrincipals gamePermissionPrincipals,
            GameWriteGate gameWriteGate,
            RecordedGameAthletes recordedGameAthletes,
            GameActions gameActions) {
        this.gameSideRepository = gameSideRepository;
        this.gameAthleteRepository = gameAthleteRepository;
        this.gameAthleteAdder = gameAthleteAdder;
        this.gameRepository = gameRepository;
        this.permissionService = permissionService;
        this.gameMetadataService = gameMetadataService;
        this.gameOwnershipResolver = gameOwnershipResolver;
        this.gameEventPublisher = gameEventPublisher;
        this.gameInviteeResolver = gameInviteeResolver;
        this.personService = personService;
        this.gamePermissionPrincipals = gamePermissionPrincipals;
        this.gameWriteGate = gameWriteGate;
        this.recordedGameAthletes = recordedGameAthletes;
        this.gameActions = gameActions;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, Boolean> areUsersInGame(Set<Long> userIds, Long gameId, PlaygroundPrincipal principal) {
        Set<Long> presentUserIds = gameAthleteRepository.findUserIdsInGame(gameId, userIds);
        return userIds.stream().collect(Collectors.toMap(Function.identity(), presentUserIds::contains));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public GameSide createSide(LockedGame locked, CreateSideRequest request, PlaygroundPrincipal principal) {
        Game game = locked.game();
        gameActions.require(Set.of(GameQuestion.ofGame(game.getId(), Action.ADD_TEAM)), locked, principal);

        GameSide side = newSide(game);
        side.setName(request.name());
        side.setDescription(request.description());
        side.setLeagueTeamId(request.leagueTeamId());
        side.setColor(request.color());
        side.setRequestId(request.requestId());
        GameSide saved = gameSideRepository.save(side);
        gameAthleteAdder.addAccounts(saved, request.userIds());

        gameEventPublisher.pushGameChanged(game.getId());
        return saved;
    }

    private GameSide newSide(Game game) {
        GameSide side = new GameSide();
        side.setGame(game);
        side.setSideNumber(gameSideRepository.nextSideNumber(game.getId()));
        return side;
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
        requirePermitted(
                PlaygroundResourceAction.REMOVE_USER,
                areOwnPlaces(unlockedPlaces, gameId, athleteIds, principal)
                        ? leaving(unlocked, principal)
                        : organizing(unlocked),
                principal);

        LockedGame locked = gameWriteGate.lockForWrite(gameId).orElseThrow(() -> gameNotFound(gameId));
        Game game = locked.game();
        List<SideRosterRow> places = gameAthleteRepository.findRosterRowsByIdIn(athleteIds);
        if (areOwnPlaces(places, gameId, athleteIds, principal)) {
            requireMayLeave(locked, principal);
        } else {
            requirePermitted(PlaygroundResourceAction.REMOVE_USER, organizing(accessTo(game)), principal);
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
        requirePermitted(PlaygroundResourceAction.DELETE, organizing(unlocked), principal);

        LockedGame locked = gameWriteGate.lockForWrite(gameId).orElseThrow(() -> sideNotFound(id));
        GameSide side = gameSideRepository.findWithLockById(id).orElseThrow(() -> sideNotFound(id));
        Game game = locked.game();
        requirePermitted(PlaygroundResourceAction.DELETE, organizing(accessTo(game)), principal);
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

    private static ResourceAttributeEnricher leaving(UnlockedGameAccess game, PlaygroundPrincipal principal) {
        return RosterResources.side(
                game.scope(), game.ownership(), game.invitees(), List.of(principal.id()), principal.id());
    }

    private static ResourceAttributeEnricher organizing(UnlockedGameAccess game) {
        return RosterResources.side(game.scope(), game.ownership(), game.invitees(), List.of(), null);
    }

    private void requirePermitted(
            PlaygroundResourceAction action, ResourceAttributeEnricher side, PlaygroundPrincipal principal) {
        RosterResources.requirePermitted(permissionService, gamePermissionPrincipals.build(principal), action, side);
    }

    private static ResourceNotFoundException gameNotFound(Long id) {
        return new ResourceNotFoundException("game", "id", id);
    }

    private static ResourceNotFoundException sideNotFound(Long id) {
        return new ResourceNotFoundException("game-side", "id", id);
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
    public Map<Long, List<Long>> getSelfRemovedUserIds(Collection<Long> gameIds, PlaygroundPrincipal principal) {
        return recordedGameAthletes.selfRemovedVisibleTo(gameIds, SecurityUtil.signedInId(principal));
    }

    private ParticipationRule ruleOf(Game game) {
        return ParticipationRule.of(gameMetadataService.getGameMetadata(game));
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

    private UnlockedGameAccess accessTo(Game game) {
        return new UnlockedGameAccess(
                GameAuthScope.of(game),
                gameOwnershipResolver.resolve(game.getId()),
                gameInviteeResolver.resolve(game.getId()));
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
}
