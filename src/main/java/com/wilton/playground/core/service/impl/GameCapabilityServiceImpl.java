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
import com.wilton.playground.core.service.GameMediaService;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameOwnershipResolver.GameOwnership;
import com.wilton.playground.core.service.GameParticipantUserIdResolver;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.GameWriteKind;
import com.wilton.playground.core.service.dto.GameCapabilities;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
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

    /**
     * Each flag a read-only game turns off, by the kind of write it offers. {@code manageEditors}, {@code addMedia}
     * and {@code moderateMedia} are absent: those writes stay open. No flag offers SCORES of its own: the score
     * editor follows {@code update}.
     */
    static final Map<String, GameWriteKind> FLAG_KINDS = Map.ofEntries(
            Map.entry("update", GameWriteKind.EDIT),
            Map.entry("delete", GameWriteKind.DELETE),
            Map.entry("start", GameWriteKind.START),
            Map.entry("end", GameWriteKind.END),
            Map.entry("cancel", GameWriteKind.CANCEL),
            Map.entry("finalizeResults", GameWriteKind.FINALIZE),
            Map.entry("unfinalizeResults", GameWriteKind.UNFINALIZE),
            Map.entry("invite", GameWriteKind.INVITE),
            Map.entry("enterStats", GameWriteKind.STATS),
            Map.entry("enterOwnStats", GameWriteKind.STATS),
            Map.entry("join", GameWriteKind.ROSTER),
            Map.entry("addParticipants", GameWriteKind.ROSTER),
            Map.entry("leave", GameWriteKind.ROSTER));

    private final GameRepository gameRepository;
    private final TeamInstanceRepository teamInstanceRepository;
    private final GameOwnershipResolver gameOwnershipResolver;
    private final GameParticipantUserIdResolver gameParticipantUserIdResolver;
    private final GameInviteeResolver gameInviteeResolver;
    private final GameMetadataService gameMetadataService;
    private final GamePermissionPrincipals gamePermissionPrincipals;
    private final PermissionService permissionService;
    private final GameWriteGate gameWriteGate;

    @Autowired
    public GameCapabilityServiceImpl(
            GameRepository gameRepository,
            TeamInstanceRepository teamInstanceRepository,
            GameOwnershipResolver gameOwnershipResolver,
            GameParticipantUserIdResolver gameParticipantUserIdResolver,
            GameInviteeResolver gameInviteeResolver,
            GameMetadataService gameMetadataService,
            GamePermissionPrincipals gamePermissionPrincipals,
            PermissionService permissionService,
            GameWriteGate gameWriteGate) {
        this.gameRepository = gameRepository;
        this.teamInstanceRepository = teamInstanceRepository;
        this.gameOwnershipResolver = gameOwnershipResolver;
        this.gameParticipantUserIdResolver = gameParticipantUserIdResolver;
        this.gameInviteeResolver = gameInviteeResolver;
        this.gameMetadataService = gameMetadataService;
        this.gamePermissionPrincipals = gamePermissionPrincipals;
        this.permissionService = permissionService;
        this.gameWriteGate = gameWriteGate;
    }

    /**
     * The resources checked for one game; a null resource means the game has no such check.
     * {@code selfTeamInstanceResource} is the viewer's own team on a team game, for {@code leave}.
     */
    record GameChecks(
            Game game,
            boolean viewerParticipates,
            ParticipationType participationType,
            boolean joinableTeamExists,
            PermissionResource gameResource,
            PermissionResource teamInstanceResource,
            PermissionResource selfTeamInstanceResource,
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
        // Read without locks, for display only: each mutation decides again under its parent lock.
        Set<Long> readOnly = gameWriteGate.readOnlyGameIds(games);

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
            Long gameId = gameChecks.game().getId();
            result.put(
                    gameId,
                    toCapabilities(
                            gameChecks,
                            allowed,
                            readOnly.contains(gameId),
                            GameWriteGate.REFUSED_WHEN_PARENT_ARCHIVED));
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

        // leave on a team game is team-instance:remove_user with the viewer on the team, as removeUserFromTeamInstance
        // checks it for a player taking themself off.
        PermissionResource selfTeamInstanceResource = null;
        if (participationType == ParticipationType.TEAM) {
            selfTeamInstanceResource = add(
                    out,
                    TEAM_INSTANCE,
                    "team-instance:game-" + gameId + ":self",
                    scoped(
                            game,
                            ResourceAttributeEnrichers.teamInstanceContext(
                                    ownership.ownerId(),
                                    ownership.editorIds(),
                                    game.getVisibility(),
                                    List.of(viewerId),
                                    invitees.pendingInviteeIds(),
                                    invitees.acceptedInviteeIds(),
                                    status)),
                    PlaygroundResourceAction.REMOVE_USER);
        }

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
                    PlaygroundResourceAction.CREATE,
                    PlaygroundResourceAction.DELETE);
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
                selfTeamInstanceResource,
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

    static GameCapabilities toCapabilities(
            GameChecks c,
            Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> allowed,
            boolean readOnly,
            Set<GameWriteKind> refused) {
        Game game = c.game();
        GameStatus status = game.getGameStatus();
        if (!can(allowed, c.gameResource(), PlaygroundResourceAction.READ)) {
            // The same game:read check every mutation path starts with: a game the viewer cannot read grants nothing.
            return GameCapabilities.none(game);
        }
        boolean terminal = TERMINAL_STATUSES.contains(status);
        // A mapped flag stays on unless the game is read-only and its kind is refused.
        Predicate<String> open = flag -> !(readOnly && refused.contains(FLAG_KINDS.get(flag)));

        // finalizeResults and unfinalizeResults follow this, not the EDIT-gated update flag.
        boolean updateAllowed = can(allowed, c.gameResource(), PlaygroundResourceAction.UPDATE) && !terminal;
        boolean joinAllowed = c.participationType() == ParticipationType.TEAM
                ? c.joinableTeamExists() && can(allowed, c.teamInstanceResource(), PlaygroundResourceAction.ADD_USER)
                : can(allowed, c.individualResource(), PlaygroundResourceAction.CREATE);
        boolean leaveAllowed = c.participationType() == ParticipationType.TEAM
                ? can(allowed, c.selfTeamInstanceResource(), PlaygroundResourceAction.REMOVE_USER)
                : can(allowed, c.individualResource(), PlaygroundResourceAction.DELETE);

        return new GameCapabilities(
                game.getId(),
                game.getLeagueId(),
                game.getGroupId(),
                status,
                true,
                updateAllowed && open.test("update"),
                can(allowed, c.gameResource(), PlaygroundResourceAction.DELETE) && !terminal && open.test("delete"),
                can(allowed, c.gameResource(), PlaygroundResourceAction.START)
                        && status == GameStatus.SCHEDULED
                        && open.test("start"),
                can(allowed, c.gameResource(), PlaygroundResourceAction.END)
                        && status == GameStatus.IN_PROGRESS
                        && open.test("end"),
                can(allowed, c.gameResource(), PlaygroundResourceAction.CANCEL)
                        && status == GameStatus.SCHEDULED
                        && open.test("cancel"),
                updateAllowed && status == GameStatus.COMPLETE && open.test("finalizeResults"),
                updateAllowed && status == GameStatus.FINALIZED && open.test("unfinalizeResults"),
                can(allowed, c.gameResource(), PlaygroundResourceAction.ADD_EDITOR),
                can(allowed, c.gameResource(), PlaygroundResourceAction.SEND_INVITATION)
                        && !terminal
                        && !INVITATION_BLOCKED_STATUSES.contains(status)
                        && open.test("invite"),
                can(allowed, c.statAnyResource(), PlaygroundResourceAction.CREATE)
                        && !terminal
                        && open.test("enterStats"),
                can(allowed, c.statOwnResource(), PlaygroundResourceAction.CREATE)
                        && c.viewerParticipates()
                        && !terminal
                        && open.test("enterOwnStats"),
                joinAllowed
                        && !terminal
                        && status != GameStatus.FINALIZED
                        && !c.viewerParticipates()
                        && open.test("join"),
                leaveAllowed && c.viewerParticipates() && open.test("leave"),
                can(allowed, c.teamInstanceResource(), PlaygroundResourceAction.CREATE)
                        && !terminal
                        && open.test("addParticipants"),
                can(allowed, c.mediaResource(), PlaygroundResourceAction.CREATE)
                        && GameMediaService.MEDIA_ADD_STATUSES.contains(status),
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
