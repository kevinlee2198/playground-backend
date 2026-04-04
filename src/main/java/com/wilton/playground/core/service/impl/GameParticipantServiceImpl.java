package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.assertBatchPermitted;
import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;
import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmitted;
import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmittedRejectNull;

import com.wilton.playground.common.core.ParticipationType;
import com.wilton.playground.common.core.StatEntryMode;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.ResourceAttributeEnricher;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.domain.sport.GameMetadataEntity;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.IndividualParticipantRepository;
import com.wilton.playground.core.repository.PlayerRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameInviteeResolver;
import com.wilton.playground.core.service.GameMediaService;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.ParticipantMetadataService;
import com.wilton.playground.core.service.dto.CreateIndividualParticipantRequest;
import com.wilton.playground.core.service.dto.CreateTeamInstanceRequest;
import com.wilton.playground.core.service.dto.UpdateIndividualParticipantRequest;
import com.wilton.playground.core.service.dto.UpdateTeamInstanceRequest;
import com.wilton.playground.core.service.dto.event.GameParticipantAddedEvent;
import com.wilton.playground.core.service.dto.event.GameParticipantRemovedEvent;
import com.wilton.playground.core.service.dto.event.GameScoreUpdatedEvent;
import com.wilton.playground.core.service.dto.event.TeamRosterUpdatedEvent;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.apache.commons.collections4.SetUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Window;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

@Service
public class GameParticipantServiceImpl implements GameParticipantService {

    private static final Logger log = LoggerFactory.getLogger(GameParticipantServiceImpl.class);

    private static final String TEAM_INSTANCE_RESOURCE_NAME = "team-instance";
    private static final String INDIVIDUAL_PARTICIPANT_RESOURCE_NAME = "individual-participant";

    private final TeamInstanceRepository teamInstanceRepository;
    private final IndividualParticipantRepository individualParticipantRepository;
    private final GameRepository gameRepository;
    private final PlayerRepository playerRepository;
    private final PermissionService permissionService;
    private final GameMetadataService gameMetadataService;
    private final ParticipantMetadataService participantMetadataService;
    private final GameMediaService gameMediaService;
    private final GameOwnershipResolver gameOwnershipResolver;
    private final GameEventPublisher gameEventPublisher;
    private final GameInviteeResolver gameInviteeResolver;

    @Autowired
    public GameParticipantServiceImpl(
            TeamInstanceRepository teamInstanceRepository,
            IndividualParticipantRepository individualParticipantRepository,
            GameRepository gameRepository,
            PlayerRepository playerRepository,
            PermissionService permissionService,
            GameMetadataService gameMetadataService,
            ParticipantMetadataService participantMetadataService,
            GameMediaService gameMediaService,
            GameOwnershipResolver gameOwnershipResolver,
            GameEventPublisher gameEventPublisher,
            GameInviteeResolver gameInviteeResolver) {
        this.teamInstanceRepository = teamInstanceRepository;
        this.individualParticipantRepository = individualParticipantRepository;
        this.gameRepository = gameRepository;
        this.playerRepository = playerRepository;
        this.permissionService = permissionService;
        this.gameMetadataService = gameMetadataService;
        this.participantMetadataService = participantMetadataService;
        this.gameMediaService = gameMediaService;
        this.gameOwnershipResolver = gameOwnershipResolver;
        this.gameEventPublisher = gameEventPublisher;
        this.gameInviteeResolver = gameInviteeResolver;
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
    public boolean isPlayerInGame(Long playerId, Long gameId, PlaygroundPrincipal principal) {
        Game game =
                gameRepository.findById(gameId).orElseThrow(() -> new ResourceNotFoundException("game", "id", gameId));
        GameMetadataEntity metadata = gameMetadataService.getGameMetadata(game);
        if (ParticipationType.TEAM == metadata.getParticipationType()) {
            return teamInstanceRepository.existsByGame_IdAndPlayers_Id(gameId, playerId);
        } else {
            return individualParticipantRepository
                    .findByGame_IdAndPlayer_Id(gameId, playerId)
                    .isPresent();
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, Boolean> arePlayersInGame(Set<Long> playerIds, Long gameId, PlaygroundPrincipal principal) {
        Set<Long> teamPlayerIds = teamInstanceRepository.findPlayerIdsInGame(gameId, playerIds);
        Set<Long> individualPlayerIds = individualParticipantRepository.findPlayerIdsInGame(gameId, playerIds);

        Set<Long> presentPlayerIds = new HashSet<>(teamPlayerIds);
        presentPlayerIds.addAll(individualPlayerIds);

        return playerIds.stream().collect(Collectors.toMap(Function.identity(), presentPlayerIds::contains));
    }

    @Override
    @Transactional
    public IndividualParticipant createIndividualParticipant(
            CreateIndividualParticipantRequest request, PlaygroundPrincipal principal) {
        Game game = gameRepository
                .findById(request.getGameId())
                .orElseThrow(() -> new ResourceNotFoundException("game", "id", request.getGameId()));
        GameMetadataEntity metadata = gameMetadataService.getGameMetadata(game);
        if (ParticipationType.INDIVIDUAL != metadata.getParticipationType()) {
            throw new IllegalArgumentException(
                    "Sport " + game.getSportType() + " does not support individual participants");
        }

        Player player = playerRepository
                .findWithUserById(request.getPlayerId())
                .orElseThrow(() -> new ResourceNotFoundException("player", "id", request.getPlayerId()));

        var ownership = gameOwnershipResolver.resolve(game.getId());
        var invitees = gameInviteeResolver.resolve(game.getId());
        canUserPerformActionStrict(
                permissionService,
                principal,
                INDIVIDUAL_PARTICIPANT_RESOURCE_NAME,
                null,
                PlaygroundResourceAction.CREATE,
                individualParticipantEnricher(game, ownership, player, invitees));

        IndividualParticipant individualParticipant = new IndividualParticipant();
        individualParticipant.setPlayer(player);
        individualParticipant.setGame(game);

        IndividualParticipant saved = individualParticipantRepository.save(individualParticipant);
        participantMetadataService.createIndividualMetadata(saved);
        gameEventPublisher.publishAfterCommit(new GameParticipantAddedEvent(
                game.getId(), Instant.now(), saved.getId(), ParticipationType.INDIVIDUAL));
        return saved;
    }

    @Override
    @Transactional
    public TeamInstance createTeamInstance(CreateTeamInstanceRequest request, PlaygroundPrincipal principal) {
        Game game = gameRepository
                .findById(request.getGameId())
                .orElseThrow(() -> new ResourceNotFoundException("game", "id", request.getGameId()));

        var ownership = gameOwnershipResolver.resolve(game.getId());
        var invitees = gameInviteeResolver.resolve(game.getId());
        canUserPerformActionStrict(
                permissionService,
                principal,
                TEAM_INSTANCE_RESOURCE_NAME,
                null,
                PlaygroundResourceAction.CREATE,
                teamInstanceEnricher(game, ownership, null, invitees));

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
        Game game =
                gameRepository.findById(gameId).orElseThrow(() -> new ResourceNotFoundException("game", "id", gameId));

        var ownership = gameOwnershipResolver.resolve(game.getId());
        var invitees = gameInviteeResolver.resolve(game.getId());
        canUserPerformActionStrict(
                permissionService,
                principal,
                TEAM_INSTANCE_RESOURCE_NAME,
                null,
                PlaygroundResourceAction.CREATE,
                teamInstanceEnricher(game, ownership, null, invitees));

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
        TeamInstance teamInstance = getTeamInstanceStrict(request.getId(), principal);
        Game game = teamInstance.getGame();

        var ownership = gameOwnershipResolver.resolve(game.getId());
        var invitees = gameInviteeResolver.resolve(game.getId());
        canUserPerformActionStrict(
                permissionService,
                principal,
                TEAM_INSTANCE_RESOURCE_NAME,
                teamInstance,
                PlaygroundResourceAction.UPDATE,
                teamInstanceEnricher(game, ownership, null, invitees));

        updateTeamInstanceFields(request, teamInstance);
        if (!request.getMetadata().isOmitted()) {
            validateStatEntryModeForScoreUpdate(game, ownership, principal);
        }
        callIfNotOmitted(request.getMetadata(), metadataInput -> {
            participantMetadataService.updateTeamMetadata(
                    teamInstance.getId(), teamInstance.getGame().getSportType(), metadataInput);
        });
        TeamInstance saved = teamInstanceRepository.save(teamInstance);
        Long savedGameId = saved.getGame().getId();
        Long savedTeamInstanceId = saved.getId();
        if (!request.getMetadata().isOmitted()) {
            gameEventPublisher.publishAfterCommit(
                    new GameScoreUpdatedEvent(savedGameId, Instant.now(), savedTeamInstanceId, ParticipationType.TEAM));
        }
        if (!request.getPlayerIds().isOmitted()) {
            gameEventPublisher.publishAfterCommit(
                    new TeamRosterUpdatedEvent(savedGameId, Instant.now(), savedTeamInstanceId));
        }
        return saved;
    }

    @Override
    @Transactional
    public List<TeamInstance> updateTeamInstances(
            List<UpdateTeamInstanceRequest> requests, PlaygroundPrincipal principal) {
        Set<Long> ids = requests.stream().map(UpdateTeamInstanceRequest::getId).collect(Collectors.toSet());
        var s = Scrollable.ofSize(ids.size());
        List<TeamInstance> teamInstances = teamInstanceRepository
                .findWithGameByIdIn(ids, s.position(), s.limit(), s.sort())
                .getContent();

        var authCtx = buildBatchAuthContext(teamInstances, ti -> ti.getGame().getId());

        assertBatchPermitted(
                permissionService,
                principal,
                TEAM_INSTANCE_RESOURCE_NAME,
                teamInstances,
                PlaygroundResourceAction.UPDATE,
                ti -> teamInstanceEnricher(
                        ti.getGame(),
                        authCtx.ownershipByGameId().get(ti.getGame().getId()),
                        null,
                        authCtx.inviteesByGameId().get(ti.getGame().getId())),
                "User cannot update all requested team instances. Batch operations require authorization for every item.");

        Map<Long, TeamInstance> teamInstanceMap =
                teamInstances.stream().collect(Collectors.toMap(TeamInstance::getId, Function.identity()));

        for (UpdateTeamInstanceRequest request : requests) {
            TeamInstance teamInstance = teamInstanceMap.get(request.getId());
            if (teamInstance != null) {
                updateTeamInstanceFields(request, teamInstance);
                if (!request.getMetadata().isOmitted()) {
                    var ownership = authCtx.ownershipByGameId()
                            .get(teamInstance.getGame().getId());
                    validateStatEntryModeForScoreUpdate(teamInstance.getGame(), ownership, principal);
                }
                callIfNotOmitted(request.getMetadata(), metadataInput -> {
                    participantMetadataService.updateTeamMetadata(
                            teamInstance.getId(), teamInstance.getGame().getSportType(), metadataInput);
                });
                Long tiGameId = teamInstance.getGame().getId();
                Long tiId = teamInstance.getId();
                if (!request.getMetadata().isOmitted()) {
                    gameEventPublisher.publishAfterCommit(
                            new GameScoreUpdatedEvent(tiGameId, Instant.now(), tiId, ParticipationType.TEAM));
                }
                if (!request.getPlayerIds().isOmitted()) {
                    gameEventPublisher.publishAfterCommit(new TeamRosterUpdatedEvent(tiGameId, Instant.now(), tiId));
                }
            }
        }

        return teamInstanceRepository.saveAll(teamInstanceMap.values());
    }

    private TeamInstance createTeamInstanceFromRequest(CreateTeamInstanceRequest request, Game game) {
        GameMetadataEntity metadata = gameMetadataService.getGameMetadata(game);
        if (ParticipationType.TEAM != metadata.getParticipationType()) {
            throw new IllegalArgumentException("Sport " + game.getSportType() + " does not support teams");
        }

        TeamInstance teamInstance = new TeamInstance();
        teamInstance.setName(request.getName());
        teamInstance.setDescription(request.getDescription());
        teamInstance.setPlayers(SetUtils.emptyIfNull(request.getPlayerIds()).stream()
                .map(playerRepository::getReferenceById)
                .collect(Collectors.toSet()));
        teamInstance.setGame(game);
        return teamInstance;
    }

    private void updateTeamInstanceFields(UpdateTeamInstanceRequest request, TeamInstance teamInstance) {
        callIfNotOmittedRejectNull(request.getName(), teamInstance::setName, "name");
        callIfNotOmitted(request.getDescription(), teamInstance::setDescription);
        callIfNotOmitted(
                request.getPlayerIds(),
                playerIds -> teamInstance.setPlayers(playerIds.stream()
                        .map(playerRepository::getReferenceById)
                        .collect(Collectors.toSet())),
                Set.of());
    }

    @Override
    @Transactional
    public IndividualParticipant updateIndividualParticipant(
            UpdateIndividualParticipantRequest request, PlaygroundPrincipal principal) {
        IndividualParticipant individualParticipant = individualParticipantRepository
                .findWithPlayerAndGameById(request.getId())
                .orElseThrow(() ->
                        new ResourceNotFoundException(INDIVIDUAL_PARTICIPANT_RESOURCE_NAME, "id", request.getId()));
        var ownership =
                gameOwnershipResolver.resolve(individualParticipant.getGame().getId());
        var invitees =
                gameInviteeResolver.resolve(individualParticipant.getGame().getId());
        canUserPerformActionStrict(
                permissionService,
                principal,
                INDIVIDUAL_PARTICIPANT_RESOURCE_NAME,
                individualParticipant,
                PlaygroundResourceAction.UPDATE,
                individualParticipantEnricher(
                        individualParticipant.getGame(), ownership, individualParticipant.getPlayer(), invitees));
        if (!request.getMetadata().isOmitted()) {
            validateStatEntryModeForScoreUpdate(individualParticipant.getGame(), ownership, principal);
        }
        callIfNotOmitted(request.getMetadata(), metadataInput -> {
            participantMetadataService.updateIndividualMetadata(
                    individualParticipant.getId(),
                    individualParticipant.getGame().getSportType(),
                    metadataInput);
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
        var s = Scrollable.ofSize(ids.size());
        List<IndividualParticipant> individualParticipants = individualParticipantRepository
                .findWithPlayerAndGameByIdIn(ids, s.position(), s.limit(), s.sort())
                .getContent();

        var authCtx =
                buildBatchAuthContext(individualParticipants, ip -> ip.getGame().getId());

        assertBatchPermitted(
                permissionService,
                principal,
                INDIVIDUAL_PARTICIPANT_RESOURCE_NAME,
                individualParticipants,
                PlaygroundResourceAction.UPDATE,
                ip -> individualParticipantEnricher(
                        ip.getGame(),
                        authCtx.ownershipByGameId().get(ip.getGame().getId()),
                        ip.getPlayer(),
                        authCtx.inviteesByGameId().get(ip.getGame().getId())),
                "User cannot update all requested individual participants. Batch operations require authorization for every item.");

        Map<Long, IndividualParticipant> participantMap = individualParticipants.stream()
                .collect(Collectors.toMap(IndividualParticipant::getId, Function.identity()));

        for (UpdateIndividualParticipantRequest request : requests) {
            IndividualParticipant participant = participantMap.get(request.getId());
            if (participant != null) {
                if (!request.getMetadata().isOmitted()) {
                    var ownership = authCtx.ownershipByGameId()
                            .get(participant.getGame().getId());
                    validateStatEntryModeForScoreUpdate(participant.getGame(), ownership, principal);
                }
                callIfNotOmitted(request.getMetadata(), metadataInput -> {
                    participantMetadataService.updateIndividualMetadata(
                            participant.getId(), participant.getGame().getSportType(), metadataInput);
                });
                if (!request.getMetadata().isOmitted()) {
                    gameEventPublisher.publishAfterCommit(new GameScoreUpdatedEvent(
                            participant.getGame().getId(),
                            Instant.now(),
                            participant.getId(),
                            ParticipationType.INDIVIDUAL));
                }
            }
        }

        return new ArrayList<>(participantMap.values());
    }

    @Override
    @Transactional
    public Optional<IndividualParticipant> deleteIndividualParticipant(Long id, PlaygroundPrincipal principal) {
        Optional<IndividualParticipant> participantOptional =
                individualParticipantRepository.findWithPlayerAndGameById(id);
        if (participantOptional.isEmpty()) {
            return participantOptional;
        }
        IndividualParticipant participant = participantOptional.get();
        Game game = participant.getGame();
        Player player = participant.getPlayer();

        var ownership = gameOwnershipResolver.resolve(game.getId());
        var invitees = gameInviteeResolver.resolve(game.getId());
        canUserPerformActionStrict(
                permissionService,
                principal,
                INDIVIDUAL_PARTICIPANT_RESOURCE_NAME,
                participant,
                PlaygroundResourceAction.DELETE,
                individualParticipantEnricher(game, ownership, player, invitees));

        Long deletedParticipantId = participant.getId();
        individualParticipantRepository.delete(participant);

        if (player.getPlaygroundUser() != null) {
            gameMediaService.endLivestreamByUserAndGame(
                    player.getPlaygroundUser().getId(), game.getId());
        }

        gameEventPublisher.publishAfterCommit(
                new GameParticipantRemovedEvent(game.getId(), Instant.now(), deletedParticipantId));
        return participantOptional;
    }

    @Override
    @Transactional
    public List<IndividualParticipant> deleteIndividualParticipants(Set<Long> ids, PlaygroundPrincipal principal) {
        var s = Scrollable.ofSize(ids.size());
        List<IndividualParticipant> participants = individualParticipantRepository
                .findWithPlayerAndGameByIdIn(ids, s.position(), s.limit(), s.sort())
                .getContent();

        var authCtx = buildBatchAuthContext(participants, ip -> ip.getGame().getId());

        assertBatchPermitted(
                permissionService,
                principal,
                INDIVIDUAL_PARTICIPANT_RESOURCE_NAME,
                participants,
                PlaygroundResourceAction.DELETE,
                ip -> individualParticipantEnricher(
                        ip.getGame(),
                        authCtx.ownershipByGameId().get(ip.getGame().getId()),
                        ip.getPlayer(),
                        authCtx.inviteesByGameId().get(ip.getGame().getId())),
                "User cannot delete all requested individual participants. Batch operations require authorization for every item.");

        participants.forEach(participant -> {
            Player player = participant.getPlayer();
            if (player.getPlaygroundUser() != null) {
                gameMediaService.endLivestreamByUserAndGame(
                        player.getPlaygroundUser().getId(),
                        participant.getGame().getId());
            }
        });

        for (IndividualParticipant p : participants) {
            gameEventPublisher.publishAfterCommit(
                    new GameParticipantRemovedEvent(p.getGame().getId(), Instant.now(), p.getId()));
        }
        individualParticipantRepository.deleteAll(participants);
        return participants;
    }

    @Override
    @Transactional
    public Optional<TeamInstance> deleteTeamInstance(Long id, PlaygroundPrincipal principal) {
        Optional<TeamInstance> teamInstanceOpt = teamInstanceRepository.findWithPlayersAndUsersById(id);
        if (teamInstanceOpt.isEmpty()) {
            return Optional.empty();
        }
        TeamInstance teamInstance = teamInstanceOpt.get();
        Game game = teamInstance.getGame();

        var ownership = gameOwnershipResolver.resolve(game.getId());
        var invitees = gameInviteeResolver.resolve(game.getId());
        canUserPerformActionStrict(
                permissionService,
                principal,
                TEAM_INSTANCE_RESOURCE_NAME,
                teamInstance,
                PlaygroundResourceAction.DELETE,
                teamInstanceEnricher(game, ownership, null, invitees));

        teamInstance.getPlayers().forEach(player -> {
            if (player.getPlaygroundUser() != null) {
                gameMediaService.endLivestreamByUserAndGame(
                        player.getPlaygroundUser().getId(), game.getId());
            }
        });

        gameEventPublisher.publishAfterCommit(
                new GameParticipantRemovedEvent(game.getId(), Instant.now(), teamInstance.getId()));
        teamInstanceRepository.deleteById(id);
        return Optional.of(teamInstance);
    }

    @Override
    @Transactional
    public List<TeamInstance> deleteTeamInstances(Set<Long> ids, PlaygroundPrincipal principal) {
        var s = Scrollable.ofSize(ids.size());
        List<TeamInstance> teamInstances = teamInstanceRepository
                .findWithGameAndPlayersAndUsersByIdIn(ids, s.position(), s.limit(), s.sort())
                .getContent();

        var authCtx = buildBatchAuthContext(teamInstances, ti -> ti.getGame().getId());

        assertBatchPermitted(
                permissionService,
                principal,
                TEAM_INSTANCE_RESOURCE_NAME,
                teamInstances,
                PlaygroundResourceAction.DELETE,
                ti -> teamInstanceEnricher(
                        ti.getGame(),
                        authCtx.ownershipByGameId().get(ti.getGame().getId()),
                        null,
                        authCtx.inviteesByGameId().get(ti.getGame().getId())),
                "User cannot delete all requested team instances. Batch operations require authorization for every item.");

        teamInstances.forEach(teamInstance -> {
            Long gameId = teamInstance.getGame().getId();
            teamInstance.getPlayers().forEach(player -> {
                if (player.getPlaygroundUser() != null) {
                    gameMediaService.endLivestreamByUserAndGame(
                            player.getPlaygroundUser().getId(), gameId);
                }
            });
        });

        for (TeamInstance ti : teamInstances) {
            gameEventPublisher.publishAfterCommit(
                    new GameParticipantRemovedEvent(ti.getGame().getId(), Instant.now(), ti.getId()));
        }
        teamInstanceRepository.deleteAllById(
                teamInstances.stream().map(TeamInstance::getId).collect(Collectors.toSet()));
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
    public Map<Long, List<Player>> getPlayersInTeamInstances(Set<Long> teamInstanceIds, PlaygroundPrincipal principal) {
        var s = Scrollable.ofSize(teamInstanceIds.size());
        return teamInstanceRepository.findAllByIdIn(teamInstanceIds, s.position(), s.limit(), s.sort()).stream()
                .collect(Collectors.toMap(
                        TeamInstance::getId, teamInstance -> new ArrayList<>(teamInstance.getPlayers())));
    }

    @Override
    @Transactional
    public TeamInstance addPlayerToTeamInstance(Long teamInstanceId, Long playerId, PlaygroundPrincipal principal) {
        TeamInstance teamInstance =
                lockTeamInstanceForPlayerAction(teamInstanceId, principal, PlaygroundResourceAction.ADD_PLAYER);
        validatePlayerExists(playerId);

        GameMetadataEntity metadata = gameMetadataService.getGameMetadata(teamInstance.getGame());
        Optional<Integer> maxTeamSize = metadata.getMaxTeamSize();
        if (maxTeamSize.isPresent()) {
            int inserted = teamInstanceRepository.addPlayerToTeamInstance(teamInstanceId, playerId, maxTeamSize.get());
            if (inserted == 0 && !teamInstanceRepository.existsByIdAndPlayers_Id(teamInstanceId, playerId)) {
                throw new IllegalStateException(
                        "Team instance " + teamInstanceId + " is full (max " + maxTeamSize.get() + " players)");
            }
        } else {
            teamInstanceRepository.addPlayerToTeamInstanceUncapped(teamInstanceId, playerId);
        }

        gameEventPublisher.publishAfterCommit(
                new TeamRosterUpdatedEvent(teamInstance.getGame().getId(), Instant.now(), teamInstanceId));
        return getTeamInstanceStrict(teamInstanceId, principal);
    }

    @Override
    @Transactional
    public TeamInstance addPlayersToTeamInstance(
            Long teamInstanceId, Set<Long> playerIds, PlaygroundPrincipal principal) {
        TeamInstance teamInstance =
                lockTeamInstanceForPlayerAction(teamInstanceId, principal, PlaygroundResourceAction.ADD_PLAYER);
        validatePlayersExist(playerIds);

        GameMetadataEntity metadata = gameMetadataService.getGameMetadata(teamInstance.getGame());
        Optional<Integer> maxTeamSize = metadata.getMaxTeamSize();
        int inserted;
        if (maxTeamSize.isPresent()) {
            inserted = teamInstanceRepository.addPlayersToTeamInstance(teamInstanceId, playerIds, maxTeamSize.get());
        } else {
            inserted = teamInstanceRepository.addPlayersToTeamInstanceUncapped(teamInstanceId, playerIds);
        }

        if (inserted != playerIds.size()) {
            log.debug(
                    "addPlayersToTeamInstance: requested {} players, inserted {} for team {}",
                    playerIds.size(),
                    inserted,
                    teamInstanceId);
        }

        gameEventPublisher.publishAfterCommit(
                new TeamRosterUpdatedEvent(teamInstance.getGame().getId(), Instant.now(), teamInstanceId));
        return getTeamInstanceStrict(teamInstanceId, principal);
    }

    @Override
    @Transactional
    public TeamInstance removePlayerFromTeamInstance(
            Long teamInstanceId, Long playerId, PlaygroundPrincipal principal) {
        TeamInstance teamInstance =
                lockTeamInstanceForPlayerAction(teamInstanceId, principal, PlaygroundResourceAction.REMOVE_PLAYER);
        Long gameId = teamInstance.getGame().getId();

        teamInstanceRepository.removePlayerFromTeamInstance(teamInstanceId, playerId);

        playerRepository.findUserIdByPlayerId(playerId).ifPresent(userId -> {
            gameMediaService.endLivestreamByUserAndGame(userId, gameId);
        });

        gameEventPublisher.publishAfterCommit(new TeamRosterUpdatedEvent(gameId, Instant.now(), teamInstanceId));
        return getTeamInstanceStrict(teamInstanceId, principal);
    }

    @Override
    @Transactional
    public TeamInstance removePlayersFromTeamInstance(
            Long teamInstanceId, Set<Long> playerIds, PlaygroundPrincipal principal) {
        if (CollectionUtils.isEmpty(playerIds)) {
            return getTeamInstanceStrict(teamInstanceId, principal);
        }

        TeamInstance teamInstance =
                lockTeamInstanceForPlayerAction(teamInstanceId, principal, PlaygroundResourceAction.REMOVE_PLAYER);
        Long gameId = teamInstance.getGame().getId();

        teamInstanceRepository.removePlayersFromTeamInstance(teamInstanceId, playerIds);

        var ps = Scrollable.ofSize(playerIds.size());
        playerRepository
                .findWithUserByIdIn(playerIds, ps.position(), ps.limit(), ps.sort())
                .forEach(player -> {
                    if (player.getPlaygroundUser() != null) {
                        gameMediaService.endLivestreamByUserAndGame(
                                player.getPlaygroundUser().getId(), gameId);
                    }
                });

        gameEventPublisher.publishAfterCommit(new TeamRosterUpdatedEvent(gameId, Instant.now(), teamInstanceId));
        return getTeamInstanceStrict(teamInstanceId, principal);
    }

    private void validatePlayerExists(Long playerId) {
        if (!playerRepository.existsById(playerId)) {
            throw new ResourceNotFoundException("player", "id", playerId);
        }
    }

    private void validatePlayersExist(Set<Long> playerIds) {
        if (CollectionUtils.isEmpty(playerIds)) {
            throw new IllegalArgumentException("playerIds must not be empty");
        }
        long count = playerRepository.countByIdIn(playerIds);
        if (count != playerIds.size()) {
            throw new ResourceNotFoundException("player", "ids", playerIds);
        }
    }

    private TeamInstance lockTeamInstanceForPlayerAction(
            Long teamInstanceId, PlaygroundPrincipal principal, PlaygroundResourceAction action) {
        TeamInstance teamInstance = teamInstanceRepository
                .findWithLockAndPlayersAndUsersById(teamInstanceId)
                .orElseThrow(() -> new ResourceNotFoundException(TEAM_INSTANCE_RESOURCE_NAME, "id", teamInstanceId));
        Game game = teamInstance.getGame();

        var ownership = gameOwnershipResolver.resolve(game.getId());
        var invitees = gameInviteeResolver.resolve(game.getId());
        canUserPerformActionStrict(
                permissionService,
                principal,
                TEAM_INSTANCE_RESOURCE_NAME,
                teamInstance,
                action,
                teamInstanceEnricher(game, ownership, teamInstance, invitees));
        return teamInstance;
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
            Game game,
            GameOwnershipResolver.GameOwnership ownership,
            TeamInstance teamInstance,
            GameInviteeResolver.GameInvitees invitees) {
        List<String> memberUserIds = null;
        if (teamInstance != null) {
            memberUserIds = teamInstance.getPlayers().stream()
                    .filter(p -> p.getPlaygroundUser() != null)
                    .map(p -> p.getPlaygroundUser().getId())
                    .toList();
        }
        return ResourceAttributeEnrichers.teamInstanceContext(
                ownership.ownerId(),
                ownership.editorIds(),
                game.getVisibility(),
                memberUserIds,
                invitees.pendingInviteeIds(),
                invitees.acceptedInviteeIds(),
                game.getGameStatus().name());
    }

    private void validateStatEntryModeForScoreUpdate(
            Game game, GameOwnershipResolver.GameOwnership ownership, PlaygroundPrincipal principal) {
        if (game.getStatEntryMode() != StatEntryMode.MANAGER_ONLY) {
            return;
        }
        boolean isManager = principal.id().equals(ownership.ownerId())
                || ownership.editorIds().contains(principal.id());
        if (!isManager) {
            throw new AccessDeniedException("Stat entry mode is MANAGER_ONLY - only game managers can update scores");
        }
    }

    private ResourceAttributeEnricher individualParticipantEnricher(
            Game game,
            GameOwnershipResolver.GameOwnership ownership,
            Player participantPlayer,
            GameInviteeResolver.GameInvitees invitees) {
        String participantUserId = null;
        if (participantPlayer != null && participantPlayer.getPlaygroundUser() != null) {
            participantUserId = participantPlayer.getPlaygroundUser().getId();
        }
        return ResourceAttributeEnrichers.individualParticipantContext(
                ownership.ownerId(),
                ownership.editorIds(),
                game.getVisibility(),
                participantUserId,
                invitees.pendingInviteeIds(),
                invitees.acceptedInviteeIds(),
                game.getGameStatus().name());
    }
}
