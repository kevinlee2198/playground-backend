package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.assertBatchPermitted;
import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;
import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmitted;
import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmittedRejectNull;
import static com.wilton.playground.core.security.GameVisibilityAttributeMaps.GAME_RESOURCE_NAME;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.ResourceAttributeEnricher;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GuestParticipant;
import com.wilton.playground.core.domain.GuestSource;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.domain.sport.GameMetadataEntity;
import com.wilton.playground.core.exception.HiddenUserNotFoundException;
import com.wilton.playground.core.repository.GameAuthRow;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GuestParticipantRepository;
import com.wilton.playground.core.repository.IndividualParticipantRepository;
import com.wilton.playground.core.repository.ParticipantAuthRow;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.repository.TeamRosterRow;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameInviteeResolver;
import com.wilton.playground.core.service.GameMediaService;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameOutcomeService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameScoreEditHook;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.GameWriteGate.GameParentLock;
import com.wilton.playground.core.service.GameWriteKind;
import com.wilton.playground.core.service.ParticipantMetadataService;
import com.wilton.playground.core.service.dto.CreateIndividualParticipantRequest;
import com.wilton.playground.core.service.dto.CreateTeamInstanceRequest;
import com.wilton.playground.core.service.dto.UpdateIndividualParticipantRequest;
import com.wilton.playground.core.service.dto.UpdateTeamInstanceRequest;
import com.wilton.playground.core.service.dto.event.GameParticipantAddedEvent;
import com.wilton.playground.core.service.dto.event.GameParticipantRemovedEvent;
import com.wilton.playground.core.service.dto.event.GameScoreUpdatedEvent;
import com.wilton.playground.core.service.dto.event.TeamRosterUpdatedEvent;
import com.wilton.playground.core.service.impl.RosterResources.RosterCheck;
import com.wilton.playground.user.controller.dto.HiddenUsers;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Window;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

@Service
class GameParticipantServiceImpl implements GameParticipantService {

    private static final Logger log = LoggerFactory.getLogger(GameParticipantServiceImpl.class);

    private static final String TEAM_INSTANCE_RESOURCE_NAME = "team-instance";
    private static final String INDIVIDUAL_PARTICIPANT_RESOURCE_NAME = "individual-participant";
    private static final String BATCH_UPDATE_PARTICIPANTS_DENIED =
            "User cannot update all requested individual participants. Batch operations require authorization for every item.";
    private static final String BATCH_DELETE_PARTICIPANTS_DENIED =
            "User cannot delete all requested individual participants. Batch operations require authorization for every item.";
    private static final String BATCH_DELETE_TEAMS_DENIED =
            "User cannot delete all requested team instances. Batch operations require authorization for every item.";

    private final TeamInstanceRepository teamInstanceRepository;
    private final IndividualParticipantRepository individualParticipantRepository;
    private final GameRepository gameRepository;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final PermissionService permissionService;
    private final GameMetadataService gameMetadataService;
    private final ParticipantMetadataService participantMetadataService;
    private final GameMediaService gameMediaService;
    private final GameOwnershipResolver gameOwnershipResolver;
    private final GameEventPublisher gameEventPublisher;
    private final GameInviteeResolver gameInviteeResolver;
    private final GuestParticipantRepository guestParticipantRepository;
    private final GamePermissionPrincipals gamePermissionPrincipals;
    private final GameOutcomeService gameOutcomeService;
    private final List<GameScoreEditHook> gameScoreEditHooks;
    private final GameWriteGate gameWriteGate;
    private final GameService gameService;
    private final RecordedGamePlayers recordedGamePlayers;
    private final HiddenUsers hiddenUsers;
    private final SelfJoinAcrossABlock selfJoinAcrossABlock;

    @Autowired
    GameParticipantServiceImpl(
            TeamInstanceRepository teamInstanceRepository,
            IndividualParticipantRepository individualParticipantRepository,
            GameRepository gameRepository,
            PlaygroundUserRepository playgroundUserRepository,
            PermissionService permissionService,
            GameMetadataService gameMetadataService,
            ParticipantMetadataService participantMetadataService,
            GameMediaService gameMediaService,
            GameOwnershipResolver gameOwnershipResolver,
            GameEventPublisher gameEventPublisher,
            GameInviteeResolver gameInviteeResolver,
            GuestParticipantRepository guestParticipantRepository,
            GamePermissionPrincipals gamePermissionPrincipals,
            GameOutcomeService gameOutcomeService,
            List<GameScoreEditHook> gameScoreEditHooks,
            GameWriteGate gameWriteGate,
            GameService gameService,
            RecordedGamePlayers recordedGamePlayers,
            HiddenUsers hiddenUsers,
            SelfJoinAcrossABlock selfJoinAcrossABlock) {
        this.teamInstanceRepository = teamInstanceRepository;
        this.individualParticipantRepository = individualParticipantRepository;
        this.gameRepository = gameRepository;
        this.playgroundUserRepository = playgroundUserRepository;
        this.permissionService = permissionService;
        this.gameMetadataService = gameMetadataService;
        this.participantMetadataService = participantMetadataService;
        this.gameMediaService = gameMediaService;
        this.gameOwnershipResolver = gameOwnershipResolver;
        this.gameEventPublisher = gameEventPublisher;
        this.gameInviteeResolver = gameInviteeResolver;
        this.guestParticipantRepository = guestParticipantRepository;
        this.gamePermissionPrincipals = gamePermissionPrincipals;
        this.gameOutcomeService = gameOutcomeService;
        this.gameScoreEditHooks = gameScoreEditHooks;
        this.gameWriteGate = gameWriteGate;
        this.gameService = gameService;
        this.recordedGamePlayers = recordedGamePlayers;
        this.hiddenUsers = hiddenUsers;
        this.selfJoinAcrossABlock = selfJoinAcrossABlock;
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
    public boolean isUserInGame(Long userId, Long gameId, PlaygroundPrincipal principal) {
        Game game =
                gameRepository.findById(gameId).orElseThrow(() -> new ResourceNotFoundException("game", "id", gameId));
        GameMetadataEntity metadata = gameMetadataService.getGameMetadata(game);
        if (ParticipationType.TEAM == metadata.getParticipationType()) {
            return teamInstanceRepository.existsByGame_IdAndRoster_Id(gameId, userId);
        } else {
            return individualParticipantRepository
                    .findByGame_IdAndUserId(gameId, userId)
                    .isPresent();
        }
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

        var ownership = gameOwnershipResolver.resolve(game.getId());
        var invitees = gameInviteeResolver.resolve(game.getId());
        canUserPerformActionStrict(
                permissionService,
                gamePermissionPrincipals.build(principal),
                INDIVIDUAL_PARTICIPANT_RESOURCE_NAME,
                null,
                PlaygroundResourceAction.CREATE,
                individualParticipantEnricher(game, ownership, userId, invitees));
        parentLock.requireWritable(game.getId(), GameWriteKind.ROSTER);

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
            throw new IllegalArgumentException(
                    "Sport " + game.getSportType() + " does not support individual participants");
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
        UnlockedGameAccess unlocked = unlockedGameAccess(List.of(gameId)).get(gameId);
        if (unlocked == null) {
            throw new ResourceNotFoundException(TEAM_INSTANCE_RESOURCE_NAME, "id", teamInstanceId);
        }
        assertCanManageGuests(unlocked.scope(), unlocked.ownership(), principal);
        GameParentLock parentLock = gameWriteGate.lockParentsOf(List.of(gameId));
        lockGames(parentLock);
        TeamInstance teamInstance = teamInstanceRepository
                .findWithLockById(teamInstanceId)
                .orElseThrow(() -> new ResourceNotFoundException(TEAM_INSTANCE_RESOURCE_NAME, "id", teamInstanceId));
        Game game = teamInstance.getGame();
        parentLock.requireCovers(game);
        assertCanManageGuests(GameAuthScope.of(game), gameOwnershipResolver.resolve(gameId), principal);
        parentLock.requireWritable(game.getId(), GameWriteKind.ROSTER);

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
            throw new IllegalArgumentException("Guest displayName must not be blank");
        }
        GuestParticipant guest = new GuestParticipant();
        guest.setDisplayName(displayName.strip());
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

        var ownership = gameOwnershipResolver.resolve(game.getId());
        var invitees = gameInviteeResolver.resolve(game.getId());
        canUserPerformActionStrict(
                permissionService,
                gamePermissionPrincipals.build(principal),
                TEAM_INSTANCE_RESOURCE_NAME,
                null,
                PlaygroundResourceAction.CREATE,
                teamInstanceEnricher(game, ownership, invitees));
        parentLock.requireWritable(game.getId(), GameWriteKind.ROSTER);

        TeamInstance teamInstanceToSave = createTeamInstanceFromRequest(request, game);
        TeamInstance saved = teamInstanceRepository.save(teamInstanceToSave);
        participantMetadataService.createTeamMetadata(saved);
        gameEventPublisher.publishAfterCommit(
                new GameParticipantAddedEvent(game.getId(), Instant.now(), saved.getId(), ParticipationType.TEAM));
        return saved;
    }

    @Override
    @Transactional
    public List<TeamInstance> createTeamInstances(
            List<CreateTeamInstanceRequest> requests, PlaygroundPrincipal principal) {
        if (requests.isEmpty()) {
            return List.of();
        }
        Long gameId = requests.getFirst().getGameId();
        boolean allSameGame = requests.stream().allMatch(r -> gameId.equals(r.getGameId()));
        if (!allSameGame) {
            throw new IllegalArgumentException("All team instance requests in a batch must target the same game");
        }
        GameParentLock parentLock = gameWriteGate.lockParentsOf(List.of(gameId));
        Game game =
                gameRepository.findById(gameId).orElseThrow(() -> new ResourceNotFoundException("game", "id", gameId));
        parentLock.requireCovers(game);

        var ownership = gameOwnershipResolver.resolve(game.getId());
        var invitees = gameInviteeResolver.resolve(game.getId());
        canUserPerformActionStrict(
                permissionService,
                gamePermissionPrincipals.build(principal),
                TEAM_INSTANCE_RESOURCE_NAME,
                null,
                PlaygroundResourceAction.CREATE,
                teamInstanceEnricher(game, ownership, invitees));
        parentLock.requireWritable(gameId, GameWriteKind.ROSTER);

        List<TeamInstance> teamInstancesToSave = requests.stream()
                .map(r -> createTeamInstanceFromRequest(r, game))
                .toList();
        List<TeamInstance> savedTeamInstances = teamInstanceRepository.saveAll(teamInstancesToSave);
        savedTeamInstances.forEach(participantMetadataService::createTeamMetadata);
        for (TeamInstance saved : savedTeamInstances) {
            gameEventPublisher.publishAfterCommit(
                    new GameParticipantAddedEvent(gameId, Instant.now(), saved.getId(), ParticipationType.TEAM));
        }
        return savedTeamInstances;
    }

    @Override
    @Transactional
    public TeamInstance updateTeamInstance(UpdateTeamInstanceRequest request, PlaygroundPrincipal principal) {
        Long gameId = teamInstanceRepository
                .findGameIdById(request.getId())
                .orElseThrow(() -> new ResourceNotFoundException(TEAM_INSTANCE_RESOURCE_NAME, "id", request.getId()));
        GameParentLock parentLock = gameWriteGate.lockParentsOf(List.of(gameId));
        Game game = gameRepository
                .findWithLockById(gameId)
                .orElseThrow(() -> new ResourceNotFoundException("game", "id", gameId));
        parentLock.requireCovers(game);
        TeamInstance teamInstance = teamInstanceRepository
                .findWithLockById(request.getId())
                .orElseThrow(() -> new ResourceNotFoundException(TEAM_INSTANCE_RESOURCE_NAME, "id", request.getId()));

        var ownership = gameOwnershipResolver.resolve(game.getId());
        var invitees = gameInviteeResolver.resolve(game.getId());
        canUserPerformActionStrict(
                permissionService,
                gamePermissionPrincipals.build(principal),
                TEAM_INSTANCE_RESOURCE_NAME,
                teamInstance,
                PlaygroundResourceAction.UPDATE,
                teamInstanceEnricher(game, ownership, invitees));
        parentLock.requireWritable(gameId, kindsOf(request).toArray(GameWriteKind[]::new));
        List<AccountsBefore> before = request.getUserIds().isOmitted() ? List.of() : accountsBefore(List.of(game));

        boolean relabelled = updateTeamInstanceFields(request, teamInstance);
        if (!request.getMetadata().isOmitted()) {
            validateStatEntryModeForScoreUpdate(game, ownership, principal);
        }
        boolean auditScoreEdit = !request.getMetadata().isOmitted() && isFinalizedLeagueGame(game);
        Map<Long, Integer> scoresBefore = auditScoreEdit ? gameOutcomeService.getTeamScores(game.getId()) : null;
        callIfNotOmitted(request.getMetadata(), metadataInput -> {
            participantMetadataService.updateTeamMetadata(
                    teamInstance.getId(), teamInstance.getGame().getSportType(), metadataInput);
            markScoreRecorded(game);
        });
        if (auditScoreEdit) {
            runScoreEditHooks(game.getId(), principal.id(), scoresBefore);
        }
        TeamInstance saved = teamInstanceRepository.save(teamInstance);
        recordLeaves(before, principal);
        publishTeamInstanceUpdate(request, gameId, relabelled);
        return saved;
    }

    @Override
    @Transactional
    public List<TeamInstance> updateTeamInstances(
            List<UpdateTeamInstanceRequest> requests, PlaygroundPrincipal principal) {
        Set<Long> ids = requests.stream().map(UpdateTeamInstanceRequest::getId).collect(Collectors.toSet());
        // Lock the parents, then the games: every affected game in ascending id order, before any query loads Game
        // state. A later lock would not refresh an already-managed Game, and request order could deadlock against an
        // overlapping batch.
        Set<Long> gameIds = teamInstanceRepository.findGameIdsByIdIn(ids);
        GameParentLock parentLock = gameWriteGate.lockParentsOf(gameIds);
        if (!gameIds.isEmpty()) {
            gameRepository.findWithLockByIdInOrderByIdAsc(gameIds);
            teamInstanceRepository.findWithLockByIdInOrderByIdAsc(ids);
        }
        var s = Scrollable.ofSize(ids.size());
        // Returns the Games locked above (already managed in this persistence context).
        List<TeamInstance> teamInstances = teamInstanceRepository
                .findWithGameByIdIn(ids, s.position(), s.limit(), s.sort())
                .getContent();
        Map<Long, TeamInstance> teamInstanceMap =
                teamInstances.stream().collect(Collectors.toMap(TeamInstance::getId, Function.identity()));
        for (UpdateTeamInstanceRequest request : requests) {
            if (!teamInstanceMap.containsKey(request.getId())) {
                throw new ResourceNotFoundException(TEAM_INSTANCE_RESOURCE_NAME, "id", request.getId());
            }
        }
        teamInstances.forEach(ti -> parentLock.requireCovers(ti.getGame()));

        var authCtx = buildBatchAuthContext(teamInstances, ti -> ti.getGame().getId());

        assertBatchPermitted(
                permissionService,
                gamePermissionPrincipals.build(principal),
                TEAM_INSTANCE_RESOURCE_NAME,
                teamInstances,
                PlaygroundResourceAction.UPDATE,
                ti -> teamInstanceEnricher(
                        ti.getGame(),
                        authCtx.ownershipByGameId().get(ti.getGame().getId()),
                        authCtx.inviteesByGameId().get(ti.getGame().getId())),
                "User cannot update all requested team instances. Batch operations require authorization for every item.");

        Map<Long, Set<GameWriteKind>> kindsByGameId = new HashMap<>();
        List<Game> rosterWrittenGames = new ArrayList<>();
        for (UpdateTeamInstanceRequest request : requests) {
            Game game = teamInstanceMap.get(request.getId()).getGame();
            kindsByGameId
                    .computeIfAbsent(game.getId(), id -> EnumSet.noneOf(GameWriteKind.class))
                    .addAll(kindsOf(request));
            if (!request.getUserIds().isOmitted()) {
                rosterWrittenGames.add(game);
            }
        }
        parentLock.requireWritable(kindsByGameId);
        List<AccountsBefore> before = accountsBefore(rosterWrittenGames);

        Map<Long, Map<Long, Integer>> scoresBeforeByAuditedGameId = new LinkedHashMap<>();
        for (UpdateTeamInstanceRequest request : requests) {
            TeamInstance teamInstance = teamInstanceMap.get(request.getId());
            Game game = teamInstance.getGame();
            boolean relabelled = updateTeamInstanceFields(request, teamInstance);
            if (!request.getMetadata().isOmitted()) {
                validateStatEntryModeForScoreUpdate(
                        game, authCtx.ownershipByGameId().get(game.getId()), principal);
                if (isFinalizedLeagueGame(game)) {
                    scoresBeforeByAuditedGameId.computeIfAbsent(game.getId(), gameOutcomeService::getTeamScores);
                }
            }
            callIfNotOmitted(request.getMetadata(), metadataInput -> {
                participantMetadataService.updateTeamMetadata(teamInstance.getId(), game.getSportType(), metadataInput);
                markScoreRecorded(game);
            });
            publishTeamInstanceUpdate(request, game.getId(), relabelled);
        }

        scoresBeforeByAuditedGameId.forEach(
                (auditedGameId, scoresBefore) -> runScoreEditHooks(auditedGameId, principal.id(), scoresBefore));

        List<TeamInstance> saved = teamInstanceRepository.saveAll(teamInstanceMap.values());
        recordLeaves(before, principal);
        return saved;
    }

    private static void markScoreRecorded(Game game) {
        if (!game.isScoreRecorded()) {
            game.setScoreRecorded(true);
        }
    }

    private static boolean isFinalizedLeagueGame(Game game) {
        return game.getGameStatus() == GameStatus.FINALIZED && game.getLeagueId() != null;
    }

    private void runScoreEditHooks(Long gameId, Long actorId, Map<Long, Integer> scoresBefore) {
        Map<Long, Integer> scoresAfter = gameOutcomeService.getTeamScores(gameId);
        if (scoresBefore.equals(scoresAfter)) {
            return;
        }
        for (GameScoreEditHook hook : gameScoreEditHooks) {
            hook.afterTeamScoreEdit(gameId, actorId, scoresBefore, scoresAfter);
        }
    }

    private TeamInstance createTeamInstanceFromRequest(CreateTeamInstanceRequest request, Game game) {
        GameMetadataEntity metadata = gameMetadataService.getGameMetadata(game);
        if (ParticipationType.TEAM != metadata.getParticipationType()) {
            throw new IllegalArgumentException("Sport " + game.getSportType() + " does not support teams");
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
        return teamInstance;
    }

    private static Set<GameWriteKind> kindsOf(UpdateTeamInstanceRequest request) {
        Set<GameWriteKind> kinds = EnumSet.noneOf(GameWriteKind.class);
        if (!request.getMetadata().isOmitted()) {
            kinds.add(GameWriteKind.SCORES);
        }
        if (!request.getName().isOmitted()
                || !request.getDescription().isOmitted()
                || !request.getUserIds().isOmitted()) {
            kinds.add(GameWriteKind.ROSTER);
        }
        if (kinds.isEmpty()) {
            kinds.add(GameWriteKind.SCORES);
        }
        return kinds;
    }

    private boolean updateTeamInstanceFields(UpdateTeamInstanceRequest request, TeamInstance teamInstance) {
        String nameBefore = teamInstance.getName();
        String descriptionBefore = teamInstance.getDescription();
        callIfNotOmittedRejectNull(request.getName(), teamInstance::setName, "name");
        callIfNotOmitted(request.getDescription(), teamInstance::setDescription);
        callIfNotOmitted(
                request.getUserIds(),
                userIds -> teamInstance.setRoster(userIds.stream()
                        .map(playgroundUserRepository::getReferenceById)
                        .collect(Collectors.toSet())),
                Set.of());
        return !Objects.equals(teamInstance.getName(), nameBefore)
                || !Objects.equals(teamInstance.getDescription(), descriptionBefore);
    }

    private void publishTeamInstanceUpdate(UpdateTeamInstanceRequest request, Long gameId, boolean relabelled) {
        boolean scoreGiven = !request.getMetadata().isOmitted();
        boolean rosterGiven = !request.getUserIds().isOmitted();
        if (scoreGiven) {
            gameEventPublisher.publishAfterCommit(
                    new GameScoreUpdatedEvent(gameId, Instant.now(), request.getId(), ParticipationType.TEAM));
        }
        if (rosterGiven) {
            gameEventPublisher.publishAfterCommit(new TeamRosterUpdatedEvent(gameId, Instant.now(), request.getId()));
        }
        if (relabelled && !scoreGiven && !rosterGiven) {
            gameEventPublisher.pushGameUpdated(gameId);
        }
    }

    @Override
    @Transactional
    public IndividualParticipant updateIndividualParticipant(
            UpdateIndividualParticipantRequest request, PlaygroundPrincipal principal) {
        UnlockedChecks checked = participantChecks(List.of(request.getId()));
        if (checked.checks().isEmpty()) {
            throw participantNotFound(request.getId());
        }
        authorizeChecks(
                INDIVIDUAL_PARTICIPANT_RESOURCE_NAME,
                PlaygroundResourceAction.UPDATE,
                checked.checks(),
                actionDenied(PlaygroundResourceAction.UPDATE, INDIVIDUAL_PARTICIPANT_RESOURCE_NAME),
                principal);
        GameParentLock parentLock = gameWriteGate.lockParentsOf(checked.gameIds());
        lockGames(parentLock);
        IndividualParticipant individualParticipant = individualParticipantRepository
                .findWithGameById(request.getId())
                .orElseThrow(() -> participantNotFound(request.getId()));
        parentLock.requireCovers(individualParticipant.getGame());
        var ownership =
                gameOwnershipResolver.resolve(individualParticipant.getGame().getId());
        var invitees =
                gameInviteeResolver.resolve(individualParticipant.getGame().getId());
        canUserPerformActionStrict(
                permissionService,
                gamePermissionPrincipals.build(principal),
                INDIVIDUAL_PARTICIPANT_RESOURCE_NAME,
                individualParticipant,
                PlaygroundResourceAction.UPDATE,
                individualParticipantEnricher(
                        individualParticipant.getGame(), ownership, individualParticipant.getUserId(), invitees));
        parentLock.requireWritable(individualParticipant.getGame().getId(), GameWriteKind.SCORES);
        if (!request.getMetadata().isOmitted()) {
            validateStatEntryModeForScoreUpdate(individualParticipant.getGame(), ownership, principal);
        }
        callIfNotOmitted(request.getMetadata(), metadataInput -> {
            participantMetadataService.updateIndividualMetadata(
                    individualParticipant.getId(),
                    individualParticipant.getGame().getSportType(),
                    metadataInput);
            markScoreRecorded(individualParticipant.getGame());
        });
        if (!request.getMetadata().isOmitted()) {
            gameEventPublisher.publishAfterCommit(new GameScoreUpdatedEvent(
                    individualParticipant.getGame().getId(),
                    Instant.now(),
                    individualParticipant.getId(),
                    ParticipationType.INDIVIDUAL));
        }
        return individualParticipant;
    }

    @Override
    @Transactional
    public List<IndividualParticipant> updateIndividualParticipants(
            List<UpdateIndividualParticipantRequest> requests, PlaygroundPrincipal principal) {
        Set<Long> ids =
                requests.stream().map(UpdateIndividualParticipantRequest::getId).collect(Collectors.toSet());
        if (ids.size() < requests.size()) {
            throw new IllegalArgumentException("A batch may name each individual participant once");
        }
        if (requests.isEmpty()) {
            return List.of();
        }
        UnlockedChecks checked = participantChecks(ids);
        if (!checked.checks().isEmpty()) {
            authorizeChecks(
                    INDIVIDUAL_PARTICIPANT_RESOURCE_NAME,
                    PlaygroundResourceAction.UPDATE,
                    checked.checks(),
                    BATCH_UPDATE_PARTICIPANTS_DENIED,
                    principal);
        }
        requireEveryParticipant(requests, checked.ids());
        GameParentLock parentLock = gameWriteGate.lockParentsOf(checked.gameIds());
        lockGames(parentLock);
        var s = Scrollable.ofSize(ids.size());
        List<IndividualParticipant> individualParticipants = individualParticipantRepository
                .findWithGameByIdIn(ids, s.position(), s.limit(), s.sort())
                .getContent();
        Map<Long, IndividualParticipant> participantMap = individualParticipants.stream()
                .collect(Collectors.toMap(IndividualParticipant::getId, Function.identity()));
        requireEveryParticipant(requests, participantMap.keySet());
        individualParticipants.forEach(ip -> parentLock.requireCovers(ip.getGame()));

        var authCtx =
                buildBatchAuthContext(individualParticipants, ip -> ip.getGame().getId());

        assertBatchPermitted(
                permissionService,
                gamePermissionPrincipals.build(principal),
                INDIVIDUAL_PARTICIPANT_RESOURCE_NAME,
                individualParticipants,
                PlaygroundResourceAction.UPDATE,
                ip -> individualParticipantEnricher(
                        ip.getGame(),
                        authCtx.ownershipByGameId().get(ip.getGame().getId()),
                        ip.getUserId(),
                        authCtx.inviteesByGameId().get(ip.getGame().getId())),
                BATCH_UPDATE_PARTICIPANTS_DENIED);

        Map<Long, Set<GameWriteKind>> kindsByGameId = new HashMap<>();
        individualParticipants.forEach(ip -> kindsByGameId.put(ip.getGame().getId(), Set.of(GameWriteKind.SCORES)));
        parentLock.requireWritable(kindsByGameId);

        for (UpdateIndividualParticipantRequest request : requests) {
            IndividualParticipant participant = participantMap.get(request.getId());
            if (!request.getMetadata().isOmitted()) {
                var ownership =
                        authCtx.ownershipByGameId().get(participant.getGame().getId());
                validateStatEntryModeForScoreUpdate(participant.getGame(), ownership, principal);
            }
            callIfNotOmitted(request.getMetadata(), metadataInput -> {
                participantMetadataService.updateIndividualMetadata(
                        participant.getId(), participant.getGame().getSportType(), metadataInput);
                markScoreRecorded(participant.getGame());
            });
            if (!request.getMetadata().isOmitted()) {
                gameEventPublisher.publishAfterCommit(new GameScoreUpdatedEvent(
                        participant.getGame().getId(),
                        Instant.now(),
                        participant.getId(),
                        ParticipationType.INDIVIDUAL));
            }
        }

        return new ArrayList<>(participantMap.values());
    }

    private static void requireEveryParticipant(
            List<UpdateIndividualParticipantRequest> requests, Set<Long> existingIds) {
        for (UpdateIndividualParticipantRequest request : requests) {
            if (!existingIds.contains(request.getId())) {
                throw participantNotFound(request.getId());
            }
        }
    }

    private static ResourceNotFoundException participantNotFound(Long id) {
        return new ResourceNotFoundException(INDIVIDUAL_PARTICIPANT_RESOURCE_NAME, "id", id);
    }

    @Override
    @Transactional
    public Optional<IndividualParticipant> deleteIndividualParticipant(Long id, PlaygroundPrincipal principal) {
        List<RosterCheck> unlockedChecks = participantChecks(List.of(id)).checks();
        if (unlockedChecks.isEmpty()) {
            return Optional.empty();
        }
        authorizeChecks(
                INDIVIDUAL_PARTICIPANT_RESOURCE_NAME,
                PlaygroundResourceAction.DELETE,
                unlockedChecks,
                actionDenied(PlaygroundResourceAction.DELETE, INDIVIDUAL_PARTICIPANT_RESOURCE_NAME),
                principal);
        GameParentLock parentLock =
                gameWriteGate.lockParentsOf(individualParticipantRepository.findGameIdsByIdIn(List.of(id)));
        lockGames(parentLock);
        Optional<IndividualParticipant> participantOptional = individualParticipantRepository.findWithLockById(id);
        if (participantOptional.isEmpty()) {
            return participantOptional;
        }
        IndividualParticipant participant = participantOptional.get();
        Game game = participant.getGame();
        parentLock.requireCovers(game);
        Long userId = participant.getUserId();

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
        List<AccountsBefore> before = accountsBefore(List.of(game));

        Long deletedParticipantId = participant.getId();
        if (vacatesOnRemoval(participant, principal)) {
            vacate(participant);
        } else {
            individualParticipantRepository.delete(participant);
        }
        recordLeaves(before, principal);

        if (userId != null) {
            gameMediaService.endLivestreamByUserAndGame(userId, game.getId());
        }

        gameEventPublisher.publishAfterCommit(
                new GameParticipantRemovedEvent(game.getId(), Instant.now(), deletedParticipantId));
        return participantOptional;
    }

    @Override
    @Transactional
    public List<IndividualParticipant> deleteIndividualParticipants(Set<Long> ids, PlaygroundPrincipal principal) {
        UnlockedChecks checked = participantChecks(ids);
        if (checked.checks().isEmpty()) {
            return List.of();
        }
        authorizeChecks(
                INDIVIDUAL_PARTICIPANT_RESOURCE_NAME,
                PlaygroundResourceAction.DELETE,
                checked.checks(),
                BATCH_DELETE_PARTICIPANTS_DENIED,
                principal);
        GameParentLock parentLock = gameWriteGate.lockParentsOf(checked.gameIds());
        lockGames(parentLock);
        Set<Long> checkedIds = checked.ids();
        individualParticipantRepository.findWithLockByIdInOrderByIdAsc(checkedIds);
        var s = Scrollable.ofSize(checkedIds.size());
        List<IndividualParticipant> participants = individualParticipantRepository
                .findWithGameByIdIn(checkedIds, s.position(), s.limit(), s.sort())
                .getContent();
        participants.forEach(ip -> parentLock.requireCovers(ip.getGame()));

        var authCtx = buildBatchAuthContext(participants, ip -> ip.getGame().getId());

        assertBatchPermitted(
                permissionService,
                gamePermissionPrincipals.build(principal),
                INDIVIDUAL_PARTICIPANT_RESOURCE_NAME,
                participants,
                PlaygroundResourceAction.DELETE,
                ip -> individualParticipantEnricher(
                        ip.getGame(),
                        authCtx.ownershipByGameId().get(ip.getGame().getId()),
                        ip.getUserId(),
                        authCtx.inviteesByGameId().get(ip.getGame().getId())),
                BATCH_DELETE_PARTICIPANTS_DENIED);

        Map<Long, Set<GameWriteKind>> kindsByGameId = new HashMap<>();
        participants.forEach(ip -> kindsByGameId.put(ip.getGame().getId(), Set.of(GameWriteKind.ROSTER)));
        parentLock.requireWritable(kindsByGameId);
        List<AccountsBefore> before = accountsBefore(
                participants.stream().map(IndividualParticipant::getGame).toList());

        participants.forEach(participant -> {
            Long userId = participant.getUserId();
            if (userId != null) {
                gameMediaService.endLivestreamByUserAndGame(
                        userId, participant.getGame().getId());
            }
        });

        for (IndividualParticipant p : participants) {
            gameEventPublisher.publishAfterCommit(
                    new GameParticipantRemovedEvent(p.getGame().getId(), Instant.now(), p.getId()));
        }
        List<IndividualParticipant> deleted = new ArrayList<>();
        for (IndividualParticipant participant : participants) {
            if (vacatesOnRemoval(participant, principal)) {
                vacate(participant);
            } else {
                deleted.add(participant);
            }
        }
        individualParticipantRepository.deleteAll(deleted);
        recordLeaves(before, principal);
        return participants;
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
        List<RosterCheck> unlockedChecks = teamDeleteChecks(List.of(id)).checks();
        if (unlockedChecks.isEmpty()) {
            return Optional.empty();
        }
        authorizeChecks(
                TEAM_INSTANCE_RESOURCE_NAME,
                PlaygroundResourceAction.DELETE,
                unlockedChecks,
                actionDenied(PlaygroundResourceAction.DELETE, TEAM_INSTANCE_RESOURCE_NAME),
                principal);
        GameParentLock parentLock = gameWriteGate.lockParentsOf(teamInstanceRepository.findGameIdsByIdIn(List.of(id)));
        lockGames(parentLock);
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
        List<AccountsBefore> before = accountsBefore(List.of(game));

        teamInstance
                .getRoster()
                .forEach(user -> gameMediaService.endLivestreamByUserAndGame(user.getId(), game.getId()));

        gameEventPublisher.publishAfterCommit(
                new GameParticipantRemovedEvent(game.getId(), Instant.now(), teamInstance.getId()));
        teamInstanceRepository.deleteById(id);
        recordLeaves(before, principal);
        return Optional.of(teamInstance);
    }

    @Override
    @Transactional
    public List<TeamInstance> deleteTeamInstances(Set<Long> ids, PlaygroundPrincipal principal) {
        UnlockedChecks checked = teamDeleteChecks(ids);
        if (checked.checks().isEmpty()) {
            return List.of();
        }
        authorizeChecks(
                TEAM_INSTANCE_RESOURCE_NAME,
                PlaygroundResourceAction.DELETE,
                checked.checks(),
                BATCH_DELETE_TEAMS_DENIED,
                principal);
        GameParentLock parentLock = gameWriteGate.lockParentsOf(checked.gameIds());
        lockGames(parentLock);
        teamInstanceRepository.findWithLockByIdInOrderByIdAsc(checked.ids());
        List<TeamInstance> teamInstances =
                teamInstanceRepository.findWithGameAndRosterByIdInOrderByIdAsc(checked.ids());
        teamInstances.forEach(ti -> parentLock.requireCovers(ti.getGame()));

        var authCtx = buildBatchAuthContext(teamInstances, ti -> ti.getGame().getId());

        assertBatchPermitted(
                permissionService,
                gamePermissionPrincipals.build(principal),
                TEAM_INSTANCE_RESOURCE_NAME,
                teamInstances,
                PlaygroundResourceAction.DELETE,
                ti -> teamInstanceEnricher(
                        ti.getGame(),
                        authCtx.ownershipByGameId().get(ti.getGame().getId()),
                        authCtx.inviteesByGameId().get(ti.getGame().getId())),
                BATCH_DELETE_TEAMS_DENIED);

        Map<Long, Set<GameWriteKind>> kindsByGameId = new HashMap<>();
        teamInstances.forEach(ti -> kindsByGameId.put(ti.getGame().getId(), Set.of(GameWriteKind.ROSTER)));
        parentLock.requireWritable(kindsByGameId);
        List<AccountsBefore> before =
                accountsBefore(teamInstances.stream().map(TeamInstance::getGame).toList());

        teamInstances.forEach(teamInstance -> {
            Long gameId = teamInstance.getGame().getId();
            teamInstance.getRoster().forEach(user -> gameMediaService.endLivestreamByUserAndGame(user.getId(), gameId));
        });

        for (TeamInstance ti : teamInstances) {
            gameEventPublisher.publishAfterCommit(
                    new GameParticipantRemovedEvent(ti.getGame().getId(), Instant.now(), ti.getId()));
        }
        teamInstanceRepository.deleteAllById(
                teamInstances.stream().map(TeamInstance::getId).collect(Collectors.toSet()));
        recordLeaves(before, principal);
        return teamInstances;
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
        TeamInstance teamInstance = lockTeamInstanceForRosterAction(
                teamInstanceId, principal, PlaygroundResourceAction.ADD_USER, List.of(userId));
        validateUserExists(userId);

        GameMetadataEntity metadata = gameMetadataService.getGameMetadata(teamInstance.getGame());
        Integer maxTeamSize = metadata.getMaxTeamSize();
        if (maxTeamSize != null) {
            int inserted = teamInstanceRepository.addUserToTeamInstance(teamInstanceId, userId, maxTeamSize);
            if (inserted == 0 && !teamInstanceRepository.existsByIdAndRoster_Id(teamInstanceId, userId)) {
                throw new IllegalStateException(
                        "Team instance " + teamInstanceId + " is full (max " + maxTeamSize + " users)");
            }
        } else {
            teamInstanceRepository.addUserToTeamInstanceUncapped(teamInstanceId, userId);
        }

        gameEventPublisher.publishAfterCommit(
                new TeamRosterUpdatedEvent(teamInstance.getGame().getId(), Instant.now(), teamInstanceId));
        return getTeamInstanceStrict(teamInstanceId, principal);
    }

    @Override
    @Transactional
    public TeamInstance addUsersToTeamInstance(Long teamInstanceId, Set<Long> userIds, PlaygroundPrincipal principal) {
        TeamInstance teamInstance = lockTeamInstanceForRosterAction(
                teamInstanceId,
                principal,
                PlaygroundResourceAction.ADD_USER,
                Objects.requireNonNullElse(userIds, Collections.emptySet()));
        validateUsersExist(userIds);

        GameMetadataEntity metadata = gameMetadataService.getGameMetadata(teamInstance.getGame());
        Integer maxTeamSize = metadata.getMaxTeamSize();
        int inserted;
        if (maxTeamSize != null) {
            inserted = teamInstanceRepository.addUsersToTeamInstance(teamInstanceId, userIds, maxTeamSize);
        } else {
            inserted = teamInstanceRepository.addUsersToTeamInstanceUncapped(teamInstanceId, userIds);
        }

        if (inserted != userIds.size()) {
            log.debug(
                    "addUsersToTeamInstance: requested {} users, inserted {} for team {}",
                    userIds.size(),
                    inserted,
                    teamInstanceId);
        }

        gameEventPublisher.publishAfterCommit(
                new TeamRosterUpdatedEvent(teamInstance.getGame().getId(), Instant.now(), teamInstanceId));
        return getTeamInstanceStrict(teamInstanceId, principal);
    }

    @Override
    @Transactional
    public TeamInstance removeUserFromTeamInstance(Long teamInstanceId, Long userId, PlaygroundPrincipal principal) {
        authorizeRosterActionUnlocked(teamInstanceId, PlaygroundResourceAction.REMOVE_USER, List.of(userId), principal);
        TeamInstance teamInstance = lockTeamInstanceForRosterAction(
                teamInstanceId, principal, PlaygroundResourceAction.REMOVE_USER, List.of(userId));
        return removeLocked(teamInstance, userId, principal);
    }

    @Override
    @Transactional
    public TeamInstance removeHiddenUserFromTeamInstance(
            Long teamInstanceId, String hiddenUserId, PlaygroundPrincipal principal) {
        authorizeRosterActionUnlocked(teamInstanceId, PlaygroundResourceAction.REMOVE_USER, List.of(), principal);
        TeamInstance teamInstance = lockTeamInstanceForRosterAction(
                teamInstanceId, principal, PlaygroundResourceAction.REMOVE_USER, List.of());
        List<Long> rosterUserIds = teamInstanceRepository.findRosterRowsByIdIn(List.of(teamInstanceId)).stream()
                .map(TeamRosterRow::getUserId)
                .filter(Objects::nonNull)
                .toList();
        Long userId = hiddenUsers
                .accountFor(hiddenUserId, teamInstance.getGame().getId(), rosterUserIds, principal)
                .orElseThrow(HiddenUserNotFoundException::new);
        return removeLocked(teamInstance, userId, principal);
    }

    private TeamInstance removeLocked(TeamInstance locked, Long userId, PlaygroundPrincipal principal) {
        Long teamInstanceId = locked.getId();
        Long gameId = locked.getGame().getId();
        List<AccountsBefore> before = accountsBefore(List.of(locked.getGame()));

        teamInstanceRepository.removeUserFromTeamInstance(teamInstanceId, userId);
        recordLeaves(before, principal);
        gameMediaService.endLivestreamByUserAndGame(userId, gameId);

        gameEventPublisher.publishAfterCommit(new TeamRosterUpdatedEvent(gameId, Instant.now(), teamInstanceId));
        return getTeamInstanceStrict(teamInstanceId, principal);
    }

    @Override
    @Transactional
    public TeamInstance removeUsersFromTeamInstance(
            Long teamInstanceId, Set<Long> userIds, PlaygroundPrincipal principal) {
        if (CollectionUtils.isEmpty(userIds)) {
            TeamInstance teamInstance = getTeamInstanceStrict(teamInstanceId, principal);
            if (!gameService.isReadable(teamInstance.getGame(), principal)) {
                throw new AccessDeniedException(rosterActionDenied(PlaygroundResourceAction.REMOVE_USER));
            }
            return teamInstance;
        }

        authorizeRosterActionUnlocked(teamInstanceId, PlaygroundResourceAction.REMOVE_USER, userIds, principal);
        TeamInstance teamInstance = lockTeamInstanceForRosterAction(
                teamInstanceId, principal, PlaygroundResourceAction.REMOVE_USER, userIds);
        Long gameId = teamInstance.getGame().getId();
        List<AccountsBefore> before = accountsBefore(List.of(teamInstance.getGame()));

        teamInstanceRepository.removeUsersFromTeamInstance(teamInstanceId, userIds);
        recordLeaves(before, principal);

        userIds.forEach(userId -> gameMediaService.endLivestreamByUserAndGame(userId, gameId));

        gameEventPublisher.publishAfterCommit(new TeamRosterUpdatedEvent(gameId, Instant.now(), teamInstanceId));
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

    private void validateUsersExist(Set<Long> userIds) {
        if (CollectionUtils.isEmpty(userIds)) {
            throw new IllegalArgumentException("userIds must not be empty");
        }
        Set<Long> existing = playgroundUserRepository.findIdsByIdIn(userIds);
        Optional<Long> lowestUnknown =
                userIds.stream().filter(userId -> !existing.contains(userId)).min(Long::compare);
        if (lowestUnknown.isPresent()) {
            throw new ResourceNotFoundException("user", "id", lowestUnknown.get());
        }
    }

    private TeamInstance lockTeamInstanceForRosterAction(
            Long teamInstanceId,
            PlaygroundPrincipal principal,
            PlaygroundResourceAction action,
            Collection<Long> targetUserIds) {
        Long gameId = teamInstanceRepository
                .findGameIdById(teamInstanceId)
                .orElseThrow(() -> new ResourceNotFoundException(TEAM_INSTANCE_RESOURCE_NAME, "id", teamInstanceId));
        GameParentLock parentLock = gameWriteGate.lockParentsOf(List.of(gameId));
        lockGames(parentLock);
        TeamInstance teamInstance = teamInstanceRepository
                .findWithLockById(teamInstanceId)
                .orElseThrow(() -> new ResourceNotFoundException(TEAM_INSTANCE_RESOURCE_NAME, "id", teamInstanceId));
        Game game = teamInstance.getGame();
        parentLock.requireCovers(game);

        var ownership = gameOwnershipResolver.resolve(game.getId());
        var invitees = gameInviteeResolver.resolve(game.getId());
        List<Long> rosterUserIds =
                teamInstance.getRoster().stream().map(PlaygroundUser::getId).toList();
        RosterResources.assertAllPermitted(
                permissionService,
                gamePermissionPrincipals.build(principal),
                TEAM_INSTANCE_RESOURCE_NAME,
                action,
                RosterResources.teamInstancePerTarget(
                        teamInstanceId, GameAuthScope.of(game), ownership, invitees, rosterUserIds, targetUserIds),
                rosterActionDenied(action));
        parentLock.requireWritable(game.getId(), GameWriteKind.ROSTER);
        if (action == PlaygroundResourceAction.ADD_USER) {
            refuseSelfJoinOntoTeam(teamInstance, ownership, targetUserIds, principal);
        }
        return teamInstance;
    }

    private void refuseSelfJoinOntoTeam(
            TeamInstance locked,
            GameOwnershipResolver.GameOwnership ownership,
            Collection<Long> userIds,
            PlaygroundPrincipal principal) {
        if (!userIds.contains(principal.id())
                || teamInstanceRepository.existsByIdAndRoster_Id(locked.getId(), principal.id())) {
            return;
        }
        selfJoinAcrossABlock.refuse(
                GameAuthScope.of(locked.getGame()),
                ownership,
                principal.id(),
                rosterActionDenied(PlaygroundResourceAction.ADD_USER));
    }

    private void lockGames(GameParentLock parentLock) {
        Set<Long> ids = parentLock.parentsByGameId().keySet();
        if (ids.size() == 1) {
            gameRepository.findWithLockById(ids.iterator().next());
        } else if (!ids.isEmpty()) {
            gameRepository.findWithLockByIdInOrderByIdAsc(ids);
        }
    }

    private List<AccountsBefore> accountsBefore(Collection<Game> games) {
        Map<Long, AccountsBefore> byGameId = new TreeMap<>();
        for (Game game : games) {
            if (game.isRecorded()) {
                byGameId.computeIfAbsent(
                        game.getId(), gameId -> new AccountsBefore(game, recordedGamePlayers.accountsOn(gameId)));
            }
        }
        return List.copyOf(byGameId.values());
    }

    private void recordLeaves(List<AccountsBefore> before, PlaygroundPrincipal principal) {
        if (before.isEmpty()) {
            return;
        }
        teamInstanceRepository.flush();
        for (AccountsBefore accounts : before) {
            Set<Long> left = new HashSet<>(accounts.userIds());
            left.removeAll(recordedGamePlayers.accountsOn(accounts.game().getId()));
            if (!left.isEmpty()) {
                recordedGamePlayers.left(accounts.game(), left, principal.id());
            }
        }
    }

    private record AccountsBefore(Game game, Set<Long> userIds) {}

    private void authorizeRosterActionUnlocked(
            Long teamInstanceId,
            PlaygroundResourceAction action,
            Collection<Long> targetUserIds,
            PlaygroundPrincipal principal) {
        List<TeamRosterRow> rows = teamInstanceRepository.findRosterRowsByIdIn(List.of(teamInstanceId));
        UnlockedGameAccess game = rows.stream()
                .findFirst()
                .map(TeamRosterRow::getGameId)
                .map(gameId -> unlockedGameAccess(List.of(gameId)).get(gameId))
                .orElseThrow(() -> new ResourceNotFoundException(TEAM_INSTANCE_RESOURCE_NAME, "id", teamInstanceId));
        List<Long> rosterUserIds = rows.stream()
                .map(TeamRosterRow::getUserId)
                .filter(Objects::nonNull)
                .toList();
        authorizeChecks(
                TEAM_INSTANCE_RESOURCE_NAME,
                action,
                RosterResources.teamInstancePerTarget(
                        teamInstanceId, game.scope(), game.ownership(), game.invitees(), rosterUserIds, targetUserIds),
                rosterActionDenied(action),
                principal);
    }

    private UnlockedChecks participantChecks(Collection<Long> ids) {
        List<ParticipantAuthRow> rows = individualParticipantRepository.findAuthRowsByIdIn(ids);
        Map<Long, UnlockedGameAccess> games = unlockedGameAccess(
                rows.stream().map(ParticipantAuthRow::getGameId).collect(Collectors.toSet()));
        List<RosterCheck> checks = new ArrayList<>();
        Set<Long> gameIds = new HashSet<>();
        for (ParticipantAuthRow row : rows) {
            UnlockedGameAccess game = games.get(row.getGameId());
            if (game != null) {
                checks.add(new RosterCheck(
                        row.getId(),
                        RosterResources.individualParticipant(
                                game.scope(), game.ownership(), game.invitees(), row.getUserId())));
                gameIds.add(row.getGameId());
            }
        }
        return new UnlockedChecks(checks, gameIds);
    }

    private UnlockedChecks teamDeleteChecks(Collection<Long> ids) {
        Map<Long, Long> gameIdByTeamId = new LinkedHashMap<>();
        for (TeamRosterRow row : teamInstanceRepository.findRosterRowsByIdIn(ids)) {
            gameIdByTeamId.put(row.getTeamInstanceId(), row.getGameId());
        }
        Map<Long, UnlockedGameAccess> games = unlockedGameAccess(new HashSet<>(gameIdByTeamId.values()));
        List<RosterCheck> checks = new ArrayList<>();
        Set<Long> gameIds = new HashSet<>();
        gameIdByTeamId.forEach((teamInstanceId, gameId) -> {
            UnlockedGameAccess game = games.get(gameId);
            if (game != null) {
                checks.add(new RosterCheck(
                        teamInstanceId,
                        RosterResources.teamInstance(game.scope(), game.ownership(), game.invitees(), null, null)));
                gameIds.add(gameId);
            }
        });
        return new UnlockedChecks(checks, gameIds);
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

    private Map<Long, UnlockedGameAccess> unlockedGameAccess(Collection<Long> gameIds) {
        if (gameIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, UnlockedGameAccess> accessByGameId = new HashMap<>();
        for (GameAuthRow row : gameRepository.findAuthRowsByIdIn(gameIds)) {
            var invitees = gameInviteeResolver.resolve(row.getId());
            var ownership = gameOwnershipResolver.resolve(row.getId());
            if (ownership.ownerId() != null) {
                accessByGameId.put(row.getId(), new UnlockedGameAccess(GameAuthScope.of(row), ownership, invitees));
            }
        }
        return accessByGameId;
    }

    private record UnlockedGameAccess(
            GameAuthScope scope,
            GameOwnershipResolver.GameOwnership ownership,
            GameInviteeResolver.GameInvitees invitees) {}

    private record UnlockedChecks(List<RosterCheck> checks, Set<Long> gameIds) {

        Set<Long> ids() {
            return checks.stream().map(RosterCheck::entityId).collect(Collectors.toSet());
        }
    }

    private static String rosterActionDenied(PlaygroundResourceAction action) {
        return actionDenied(action, TEAM_INSTANCE_RESOURCE_NAME);
    }

    private static String actionDenied(PlaygroundResourceAction action, String kind) {
        return "User cannot " + action + " on " + kind;
    }

    private record BatchAuthContext(
            Map<Long, GameOwnershipResolver.GameOwnership> ownershipByGameId,
            Map<Long, GameInviteeResolver.GameInvitees> inviteesByGameId) {}

    private <T> BatchAuthContext buildBatchAuthContext(List<T> entities, Function<T, Long> gameIdExtractor) {
        Map<Long, GameOwnershipResolver.GameOwnership> ownershipMap = new HashMap<>();
        Map<Long, GameInviteeResolver.GameInvitees> inviteeMap = new HashMap<>();
        for (T entity : entities) {
            Long gameId = gameIdExtractor.apply(entity);
            ownershipMap.computeIfAbsent(gameId, gameOwnershipResolver::resolve);
            inviteeMap.computeIfAbsent(gameId, gameInviteeResolver::resolve);
        }
        return new BatchAuthContext(ownershipMap, inviteeMap);
    }

    private ResourceAttributeEnricher teamInstanceEnricher(
            Game game, GameOwnershipResolver.GameOwnership ownership, GameInviteeResolver.GameInvitees invitees) {
        return RosterResources.teamInstance(GameAuthScope.of(game), ownership, invitees, null, null);
    }

    private void validateStatEntryModeForScoreUpdate(
            Game game, GameOwnershipResolver.GameOwnership ownership, PlaygroundPrincipal principal) {
        if (!game.isRecorded() && game.getStatEntryMode() != StatEntryMode.MANAGER_ONLY) {
            return;
        }
        boolean isManager = principal.id().equals(ownership.ownerId())
                || ownership.editorIds().contains(principal.id());
        if (isManager) {
            return;
        }
        if (game.isRecorded()) {
            throw new AccessDeniedException("Only the game's organizers can change the score of a recorded game");
        }
        throw new AccessDeniedException("Stat entry mode is MANAGER_ONLY - only game managers can update scores");
    }

    private ResourceAttributeEnricher individualParticipantEnricher(
            Game game,
            GameOwnershipResolver.GameOwnership ownership,
            Long participantUserId,
            GameInviteeResolver.GameInvitees invitees) {
        return RosterResources.individualParticipant(GameAuthScope.of(game), ownership, invitees, participantUserId);
    }
}
