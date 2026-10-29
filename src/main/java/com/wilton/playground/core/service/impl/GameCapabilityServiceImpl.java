package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.ResourceAttributeEnricher;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.domain.sport.GameMetadataEntity;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.GameCapabilityService;
import com.wilton.playground.core.service.GameInviteeResolver;
import com.wilton.playground.core.service.GameInviteeResolver.GameInvitees;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameOwnershipResolver.GameOwnership;
import com.wilton.playground.core.service.GameParticipantUserIdResolver;
import com.wilton.playground.core.service.dto.GameCapabilities;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GameCapabilityServiceImpl implements GameCapabilityService {

    private static final String GAME = "game";
    private static final String TEAM_INSTANCE = "team-instance";
    private static final String INDIVIDUAL_PARTICIPANT = "individual-participant";
    private static final String GAME_MEDIA = "game_media";

    /**
     * Cerbos stat resource per sport. All stat policies for a sport carry identical rules, so the first
     * is representative. Core cannot import {@code statistic}, hence the literal map. SOFTBALL and SWIM
     * have no stat policies, so their games never grant stat entry.
     */
    static final Map<SportType, String> STAT_RESOURCE_BY_SPORT = Map.of(
            SportType.BASKETBALL, "basketball-stats",
            SportType.FOOTBALL, "football-offensive-stats",
            SportType.BASEBALL, "baseball-batting-stats",
            SportType.TENNIS, "tennis-stats",
            SportType.VOLLEYBALL, "volleyball-stats",
            SportType.PICKLEBALL, "pickleball-stats");

    private static final Set<GameStatus> TERMINAL_STATUSES = EnumSet.of(GameStatus.CANCELLED, GameStatus.FORFEITED);

    /** Statuses {@code GameInvitationServiceImpl} refuses to send invitations in. */
    private static final Set<GameStatus> INVITATION_BLOCKED_STATUSES =
            EnumSet.of(GameStatus.COMPLETE, GameStatus.FINALIZED);

    /** Statuses {@code GameMediaServiceImpl.validateGameStatusForMedia} accepts for adding media. */
    private static final Set<GameStatus> MEDIA_ADD_STATUSES = EnumSet.of(GameStatus.IN_PROGRESS, GameStatus.COMPLETE);

    private final GameRepository gameRepository;
    private final TeamInstanceRepository teamInstanceRepository;
    private final GameOwnershipResolver gameOwnershipResolver;
    private final GameParticipantUserIdResolver gameParticipantUserIdResolver;
    private final GameInviteeResolver gameInviteeResolver;
    private final GameMetadataService gameMetadataService;
    private final GamePermissionPrincipals gamePermissionPrincipals;
    private final PermissionService permissionService;

    @Autowired
    public GameCapabilityServiceImpl(
            GameRepository gameRepository,
            TeamInstanceRepository teamInstanceRepository,
            GameOwnershipResolver gameOwnershipResolver,
            GameParticipantUserIdResolver gameParticipantUserIdResolver,
            GameInviteeResolver gameInviteeResolver,
            GameMetadataService gameMetadataService,
            GamePermissionPrincipals gamePermissionPrincipals,
            PermissionService permissionService) {
        this.gameRepository = gameRepository;
        this.teamInstanceRepository = teamInstanceRepository;
        this.gameOwnershipResolver = gameOwnershipResolver;
        this.gameParticipantUserIdResolver = gameParticipantUserIdResolver;
        this.gameInviteeResolver = gameInviteeResolver;
        this.gameMetadataService = gameMetadataService;
        this.gamePermissionPrincipals = gamePermissionPrincipals;
        this.permissionService = permissionService;
    }

    /** The resources checked for one game; a null resource means the sport has no such check. */
    private record GameChecks(
            Game game,
            boolean viewerParticipates,
            ParticipationType participationType,
            boolean joinableTeamExists,
            PermissionResource gameResource,
            PermissionResource teamInstanceResource,
            PermissionResource individualResource,
            PermissionResource statAnyResource,
            PermissionResource statOwnResource,
            PermissionResource mediaResource) {}

    @Override
    @Transactional(readOnly = true)
    public Map<Long, GameCapabilities> capabilitiesFor(Collection<Long> gameIds, PlaygroundPrincipal principal) {
        Map<Long, GameCapabilities> result = new HashMap<>();
        if (gameIds.isEmpty()) {
            return result;
        }
        List<Game> games = gameRepository.findAllById(new LinkedHashSet<>(gameIds));
        if (principal == null) {
            for (Game game : games) {
                result.put(game.getId(), GameCapabilities.none(game));
            }
            return result;
        }

        Map<Long, List<TeamInstance>> teamsByGame = new HashMap<>();
        for (TeamInstance team : teamInstanceRepository.findWithRosterByGame_IdIn(
                games.stream().map(Game::getId).toList())) {
            teamsByGame
                    .computeIfAbsent(team.getGame().getId(), _ -> new ArrayList<>())
                    .add(team);
        }

        List<GameChecks> checks = new ArrayList<>();
        List<PermissionActionsOnResource> requests = new ArrayList<>();
        for (Game game : games) {
            GameChecks gameChecks =
                    buildChecks(game, principal, teamsByGame.getOrDefault(game.getId(), List.of()), requests);
            checks.add(gameChecks);
        }

        Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> allowed =
                permissionService.hasPermission(gamePermissionPrincipals.build(principal), requests);

        for (GameChecks gameChecks : checks) {
            result.put(gameChecks.game().getId(), toCapabilities(gameChecks, allowed));
        }
        return result;
    }

    private GameChecks buildChecks(
            Game game, PlaygroundPrincipal principal, List<TeamInstance> teams, List<PermissionActionsOnResource> out) {
        Long gameId = game.getId();
        Long viewerId = principal.id();
        GameOwnership ownership = gameOwnershipResolver.resolve(gameId);
        List<Long> participantUserIds = List.copyOf(gameParticipantUserIdResolver.resolveParticipantUserIds(gameId));
        GameInvitees invitees = gameInviteeResolver.resolve(gameId);
        GameMetadataEntity metadata = gameMetadataService.getGameMetadata(game);
        ParticipationType participationType = metadata.getParticipationType();
        Integer maxTeamSize = metadata.getMaxTeamSize();
        // Mirrors addUserToTeamInstance: the join is refused when every team is at max size.
        boolean joinableTeamExists = teams.stream()
                .anyMatch(team -> maxTeamSize == null || team.getRoster().size() < maxTeamSize);
        String status = game.getGameStatus().name();

        PermissionResource gameResource = add(
                out,
                GAME,
                "game:" + gameId,
                scoped(
                        game,
                        ResourceAttributeEnrichers.gameReadContext(
                                ownership.ownerId(),
                                ownership.editorIds(),
                                game.getVisibility(),
                                participantUserIds,
                                invitees.pendingInviteeIds(),
                                invitees.acceptedInviteeIds())),
                PlaygroundResourceAction.READ,
                PlaygroundResourceAction.UPDATE,
                PlaygroundResourceAction.DELETE,
                PlaygroundResourceAction.START,
                PlaygroundResourceAction.END,
                PlaygroundResourceAction.CANCEL,
                PlaygroundResourceAction.ADD_EDITOR,
                PlaygroundResourceAction.SEND_INVITATION);

        // addParticipants is team-instance:create for both participation types (O10); join on a team game
        // is team-instance:add_user for the viewer with an empty roster.
        PermissionResource teamInstanceResource = add(
                out,
                TEAM_INSTANCE,
                "team-instance:game-" + gameId,
                scoped(
                        game,
                        ResourceAttributeEnrichers.teamInstanceContext(
                                ownership.ownerId(),
                                ownership.editorIds(),
                                game.getVisibility(),
                                List.of(),
                                invitees.pendingInviteeIds(),
                                invitees.acceptedInviteeIds(),
                                status)),
                participationType == ParticipationType.TEAM
                        ? new PlaygroundResourceAction[] {
                            PlaygroundResourceAction.CREATE, PlaygroundResourceAction.ADD_USER
                        }
                        : new PlaygroundResourceAction[] {PlaygroundResourceAction.CREATE});

        PermissionResource individualResource = null;
        if (participationType == ParticipationType.INDIVIDUAL) {
            individualResource = add(
                    out,
                    INDIVIDUAL_PARTICIPANT,
                    "individual-participant:game-" + gameId,
                    scoped(
                            game,
                            ResourceAttributeEnrichers.individualParticipantContext(
                                    ownership.ownerId(),
                                    ownership.editorIds(),
                                    game.getVisibility(),
                                    viewerId,
                                    invitees.pendingInviteeIds(),
                                    invitees.acceptedInviteeIds(),
                                    status)),
                    PlaygroundResourceAction.CREATE);
        }

        PermissionResource statAnyResource = null;
        PermissionResource statOwnResource = null;
        String statResource = STAT_RESOURCE_BY_SPORT.get(game.getSportType());
        if (statResource != null) {
            statAnyResource = add(
                    out,
                    statResource,
                    "stats-any:" + gameId,
                    statEnricher(game, ownership, participantUserIds, null),
                    PlaygroundResourceAction.CREATE);
            statOwnResource = add(
                    out,
                    statResource,
                    "stats-own:" + gameId,
                    statEnricher(game, ownership, participantUserIds, viewerId),
                    PlaygroundResourceAction.CREATE);
        }

        PermissionResource mediaResource = add(
                out,
                GAME_MEDIA,
                "game-media:" + gameId,
                ResourceAttributeEnrichers.gameContext(ownership.ownerId(), ownership.editorIds(), participantUserIds),
                PlaygroundResourceAction.CREATE,
                PlaygroundResourceAction.DELETE);

        return new GameChecks(
                game,
                participantUserIds.contains(viewerId),
                participationType,
                joinableTeamExists,
                gameResource,
                teamInstanceResource,
                individualResource,
                statAnyResource,
                statOwnResource,
                mediaResource);
    }

    private static ResourceAttributeEnricher scoped(Game game, ResourceAttributeEnricher base) {
        return ResourceAttributeEnrichers.withGameScope(base, game.getGroupId(), game.getLeagueId());
    }

    private static ResourceAttributeEnricher statEnricher(
            Game game, GameOwnership ownership, List<Long> participantUserIds, Long targetUserId) {
        return scoped(
                game,
                ResourceAttributeEnrichers.statisticContext(
                        ownership.ownerId(),
                        ownership.editorIds(),
                        participantUserIds,
                        game.getGameStatus().name(),
                        game.getStatEntryMode().name(),
                        targetUserId));
    }

    private static PermissionResource add(
            List<PermissionActionsOnResource> out,
            String kind,
            String id,
            ResourceAttributeEnricher enricher,
            PlaygroundResourceAction... actions) {
        PermissionResource resource = PermissionResource.builder()
                .kind(kind)
                .id(id)
                .attributes(enricher.enrich())
                .build();
        out.add(new PermissionActionsOnResource(resource, actions));
        return resource;
    }

    private static GameCapabilities toCapabilities(
            GameChecks c, Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> allowed) {
        Game game = c.game();
        GameStatus status = game.getGameStatus();
        if (!can(allowed, c.gameResource(), PlaygroundResourceAction.READ)) {
            // The same game:read check every mutation path starts with: a game the viewer cannot read grants nothing.
            return GameCapabilities.none(game);
        }
        boolean terminal = TERMINAL_STATUSES.contains(status);

        boolean update = can(allowed, c.gameResource(), PlaygroundResourceAction.UPDATE) && !terminal;
        boolean joinAllowed = c.participationType() == ParticipationType.TEAM
                ? c.joinableTeamExists() && can(allowed, c.teamInstanceResource(), PlaygroundResourceAction.ADD_USER)
                : can(allowed, c.individualResource(), PlaygroundResourceAction.CREATE);

        return new GameCapabilities(
                game.getId(),
                game.getLeagueId(),
                game.getGroupId(),
                status,
                true,
                update,
                can(allowed, c.gameResource(), PlaygroundResourceAction.DELETE) && !terminal,
                can(allowed, c.gameResource(), PlaygroundResourceAction.START) && status == GameStatus.SCHEDULED,
                can(allowed, c.gameResource(), PlaygroundResourceAction.END) && status == GameStatus.IN_PROGRESS,
                can(allowed, c.gameResource(), PlaygroundResourceAction.CANCEL) && status == GameStatus.SCHEDULED,
                update && status == GameStatus.COMPLETE,
                update && status == GameStatus.FINALIZED,
                can(allowed, c.gameResource(), PlaygroundResourceAction.ADD_EDITOR),
                can(allowed, c.gameResource(), PlaygroundResourceAction.SEND_INVITATION)
                        && !terminal
                        && !INVITATION_BLOCKED_STATUSES.contains(status),
                can(allowed, c.statAnyResource(), PlaygroundResourceAction.CREATE) && !terminal,
                can(allowed, c.statOwnResource(), PlaygroundResourceAction.CREATE)
                        && c.viewerParticipates()
                        && !terminal,
                joinAllowed && !terminal && status != GameStatus.FINALIZED && !c.viewerParticipates(),
                can(allowed, c.teamInstanceResource(), PlaygroundResourceAction.CREATE) && !terminal,
                can(allowed, c.mediaResource(), PlaygroundResourceAction.CREATE) && MEDIA_ADD_STATUSES.contains(status),
                can(allowed, c.mediaResource(), PlaygroundResourceAction.DELETE));
    }

    private static boolean can(
            Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> allowed,
            PermissionResource resource,
            PlaygroundResourceAction action) {
        if (resource == null) {
            return false;
        }
        Map<PlaygroundResourceAction, Boolean> byAction = allowed.get(resource);
        return byAction != null && Boolean.TRUE.equals(byAction.get(action));
    }
}
