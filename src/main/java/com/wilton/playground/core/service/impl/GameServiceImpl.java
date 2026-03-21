package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;
import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmitted;
import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmittedRejectNull;

import com.wilton.playground.common.core.GameInvitationStatus;
import com.wilton.playground.common.core.GameRole;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.repository.keyset.KeysetConfig;
import com.wilton.playground.common.repository.keyset.KeysetQueryBuilder;
import com.wilton.playground.common.repository.keyset.KeysetWindows;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.queryplan.AttributeMapping;
import com.wilton.playground.common.security.queryplan.JpaQueryPlanAdapter;
import com.wilton.playground.common.security.queryplan.QueryPlanResult;
import com.wilton.playground.common.security.queryplan.SqlAttributeMapping;
import com.wilton.playground.common.security.queryplan.SqlFragment;
import com.wilton.playground.common.security.queryplan.SqlQueryPlanAdapter;
import com.wilton.playground.common.security.queryplan.SqlQueryPlanResult;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.service.geo.LocationService;
import com.wilton.playground.core.controller.dto.GameSortFieldInputGraphQLDto;
import com.wilton.playground.core.controller.dto.GameSortInputGraphQLDto;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameInvitation;
import com.wilton.playground.core.domain.GameMember;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.repository.GameMemberRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameInviteeResolver;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameParticipantUserIdResolver;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.core.service.dto.GameSearchResult;
import com.wilton.playground.core.service.dto.QueryGameRequest;
import com.wilton.playground.core.service.dto.UpdateGameRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.BlockedUserContext;
import dev.cerbos.sdk.PlanResourcesResult;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Subquery;
import java.time.Instant;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GameServiceImpl implements GameService {
    public static final String GAME_RESOURCE_NAME = "game";

    /**
     * Maps Cerbos resource attribute references to JPA predicates for translating
     * planResources CONDITIONAL results into JPA Specifications.
     *
     * <ul>
     *   <li>{@code game_visibility} - maps to the {@code visibility} column on the game table.</li>
     *   <li>{@code game_owner_id} - subquery join to {@code game_member} where role = OWNER.</li>
     *   <li>{@code game_editor_ids} - subquery join to {@code game_member} where role = EDITOR.</li>
     *   <li>{@code game_participant_ids} - subquery checking both team_player (via team_instance)
     *       and individual_participant paths.</li>
     *   <li>{@code game_pending_invitee_ids} - subquery checking game_invitation with PENDING status.</li>
     *   <li>{@code game_accepted_invitee_ids} - subquery checking game_invitation with ACCEPTED status.</li>
     * </ul>
     */
    private static final Map<String, AttributeMapping<Game>> GAME_ATTR_MAP = buildGameAttrMap();

    private static Map<String, AttributeMapping<Game>> buildGameAttrMap() {
        Map<String, AttributeMapping<Game>> map = new HashMap<>();

        map.put(
                "request.resource.attr.game_visibility",
                new AttributeMapping.PathMapping<>(root -> root.get("visibility")));

        map.put("request.resource.attr.game_owner_id", new AttributeMapping.PredicateMapping<>((cb, root, op, val) -> {
            Subquery<Long> sq = cb.createQuery().subquery(Long.class);
            var member = sq.from(GameMember.class);
            sq.select(cb.literal(1L));
            sq.where(
                    cb.equal(member.get("game").get("id"), root.get("id")),
                    cb.equal(member.get("role"), GameRole.OWNER),
                    cb.equal(member.get("user").get("id"), val));
            return cb.exists(sq);
        }));

        map.put(
                "request.resource.attr.game_editor_ids",
                new AttributeMapping.PredicateMapping<>((cb, root, op, val) -> {
                    Subquery<Long> sq = cb.createQuery().subquery(Long.class);
                    var member = sq.from(GameMember.class);
                    sq.select(cb.literal(1L));
                    sq.where(
                            cb.equal(member.get("game").get("id"), root.get("id")),
                            cb.equal(member.get("role"), GameRole.EDITOR),
                            cb.equal(member.get("user").get("id"), val));
                    return cb.exists(sq);
                }));

        map.put(
                "request.resource.attr.game_participant_ids",
                new AttributeMapping.PredicateMapping<>((cb, root, op, val) -> {
                    // Path 1: team participant via team_instance -> team_player -> player -> user
                    Subquery<Long> teamSq = cb.createQuery().subquery(Long.class);
                    var ti = teamSq.from(TeamInstance.class);
                    Join<TeamInstance, Player> tp = ti.join("players", JoinType.INNER);
                    teamSq.select(cb.literal(1L));
                    teamSq.where(
                            cb.equal(ti.get("game").get("id"), root.get("id")),
                            cb.equal(tp.get("playgroundUser").get("id"), val));

                    // Path 2: individual participant -> player -> user
                    Subquery<Long> ipSq = cb.createQuery().subquery(Long.class);
                    var ip = ipSq.from(IndividualParticipant.class);
                    ipSq.select(cb.literal(1L));
                    ipSq.where(
                            cb.equal(ip.get("game").get("id"), root.get("id")),
                            cb.equal(ip.get("player").get("playgroundUser").get("id"), val));

                    return cb.or(cb.exists(teamSq), cb.exists(ipSq));
                }));

        map.put(
                "request.resource.attr.game_pending_invitee_ids",
                new AttributeMapping.PredicateMapping<>((cb, root, op, val) -> {
                    Subquery<Long> sq = cb.createQuery().subquery(Long.class);
                    var gi = sq.from(GameInvitation.class);
                    sq.select(cb.literal(1L));
                    sq.where(
                            cb.equal(gi.get("game").get("id"), root.get("id")),
                            cb.equal(gi.get("status"), GameInvitationStatus.PENDING),
                            cb.equal(gi.get("invitee").get("id"), val));
                    return cb.exists(sq);
                }));

        map.put(
                "request.resource.attr.game_accepted_invitee_ids",
                new AttributeMapping.PredicateMapping<>((cb, root, op, val) -> {
                    Subquery<Long> sq = cb.createQuery().subquery(Long.class);
                    var gi = sq.from(GameInvitation.class);
                    sq.select(cb.literal(1L));
                    sq.where(
                            cb.equal(gi.get("game").get("id"), root.get("id")),
                            cb.equal(gi.get("status"), GameInvitationStatus.ACCEPTED),
                            cb.equal(gi.get("invitee").get("id"), val));
                    return cb.exists(sq);
                }));

        return Map.copyOf(map);
    }

    /**
     * Maps Cerbos resource attribute references to SQL fragments for translating
     * planResources CONDITIONAL results into native SQL WHERE clauses.
     */
    private static final Map<String, SqlAttributeMapping> GAME_SQL_ATTR_MAP = buildGameSqlAttrMap();

    private static Map<String, SqlAttributeMapping> buildGameSqlAttrMap() {
        Map<String, SqlAttributeMapping> map = new HashMap<>();

        map.put("request.resource.attr.game_visibility", new SqlAttributeMapping.ColumnMapping("g.visibility"));

        map.put(
                "request.resource.attr.game_owner_id",
                new SqlAttributeMapping.SqlFragmentMapping((op, val, prefix) -> new SqlFragment(
                        "EXISTS (SELECT 1 FROM game_member gm WHERE gm.game_id = g.id"
                                + " AND gm.role = 'OWNER' AND gm.user_id = :" + prefix + ")",
                        Map.of(prefix, val))));

        map.put(
                "request.resource.attr.game_editor_ids",
                new SqlAttributeMapping.SqlFragmentMapping((op, val, prefix) -> new SqlFragment(
                        "EXISTS (SELECT 1 FROM game_member gm WHERE gm.game_id = g.id"
                                + " AND gm.role = 'EDITOR' AND gm.user_id = :" + prefix + ")",
                        Map.of(prefix, val))));

        map.put(
                "request.resource.attr.game_participant_ids",
                new SqlAttributeMapping.SqlFragmentMapping((op, val, prefix) -> new SqlFragment(
                        "(EXISTS (SELECT 1 FROM team_instance ti JOIN team_player tp ON tp.team_id = ti.id"
                                + " JOIN player p ON p.id = tp.player_id"
                                + " WHERE ti.game_id = g.id AND p.user_id = :" + prefix + ")"
                                + " OR EXISTS (SELECT 1 FROM individual_participant ip"
                                + " JOIN player p2 ON p2.id = ip.player_id"
                                + " WHERE ip.game_id = g.id AND p2.user_id = :" + prefix + "))",
                        Map.of(prefix, val))));

        map.put(
                "request.resource.attr.game_pending_invitee_ids",
                new SqlAttributeMapping.SqlFragmentMapping((op, val, prefix) -> new SqlFragment(
                        "EXISTS (SELECT 1 FROM game_invitation gi WHERE gi.game_id = g.id"
                                + " AND gi.status = 'PENDING' AND gi.invitee_id = :" + prefix + ")",
                        Map.of(prefix, val))));

        map.put(
                "request.resource.attr.game_accepted_invitee_ids",
                new SqlAttributeMapping.SqlFragmentMapping((op, val, prefix) -> new SqlFragment(
                        "EXISTS (SELECT 1 FROM game_invitation gi WHERE gi.game_id = g.id"
                                + " AND gi.status = 'ACCEPTED' AND gi.invitee_id = :" + prefix + ")",
                        Map.of(prefix, val))));

        return Map.copyOf(map);
    }

    private final EntityManager entityManager;
    private final GameRepository gameRepository;
    private final PermissionService permissionService;
    private final LocationService locationService;
    private final GameMetadataService gameMetadataService;
    private final GameOwnershipResolver gameOwnershipResolver;
    private final GameMemberRepository gameMemberRepository;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final GameParticipantUserIdResolver gameParticipantUserIdResolver;
    private final GameInviteeResolver gameInviteeResolver;

    @Autowired
    public GameServiceImpl(
            EntityManager entityManager,
            GameRepository gameRepository,
            PermissionService permissionService,
            LocationService locationService,
            GameMetadataService gameMetadataService,
            GameOwnershipResolver gameOwnershipResolver,
            GameMemberRepository gameMemberRepository,
            PlaygroundUserRepository playgroundUserRepository,
            GameParticipantUserIdResolver gameParticipantUserIdResolver,
            GameInviteeResolver gameInviteeResolver) {
        this.entityManager = entityManager;
        this.gameRepository = gameRepository;
        this.permissionService = permissionService;
        this.locationService = locationService;
        this.gameMetadataService = gameMetadataService;
        this.gameOwnershipResolver = gameOwnershipResolver;
        this.gameMemberRepository = gameMemberRepository;
        this.playgroundUserRepository = playgroundUserRepository;
        this.gameParticipantUserIdResolver = gameParticipantUserIdResolver;
        this.gameInviteeResolver = gameInviteeResolver;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Game> getGame(Long id, PlaygroundPrincipal principal) {
        Optional<Game> game = gameRepository.findById(id);
        game.ifPresent(value -> {
            var ownership = gameOwnershipResolver.resolve(value.getId());
            List<String> participantUserIds =
                    List.copyOf(gameParticipantUserIdResolver.resolveParticipantUserIds(value.getId()));
            var invitees = gameInviteeResolver.resolve(value.getId());
            canUserPerformActionStrict(
                    permissionService,
                    principal,
                    GAME_RESOURCE_NAME,
                    value,
                    PlaygroundResourceAction.READ,
                    ResourceAttributeEnrichers.gameReadContext(
                            ownership.ownerId(),
                            ownership.editorIds(),
                            value.getVisibility(),
                            participantUserIds,
                            invitees.pendingInviteeIds(),
                            invitees.acceptedInviteeIds()));
        });
        return game;
    }

    @Override
    @Transactional(readOnly = true)
    public Game getGameStrict(Long id, PlaygroundPrincipal principal) throws ResourceNotFoundException {
        return getGame(id, principal).orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", id));
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Game> getGames(
            Set<Long> ids,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        if (ids.isEmpty()) {
            return Window.from(Collections.emptyList(), ignored -> ScrollPosition.keyset(), false);
        }

        if (principal == null) {
            principal = SecurityUtil.getAnonymousUser();
        }

        Specification<Game> baseSpec = (root, query, cb) -> root.get("id").in(ids);
        PermissionPrincipal permPrincipal = SecurityUtil.buildPrincipalWithBlockedIds(principal, blockedUserContext);
        PlanResourcesResult plan = permissionService.planResources(permPrincipal, GAME_RESOURCE_NAME, "read");
        QueryPlanResult<Game> result = JpaQueryPlanAdapter.toSpecification(plan, GAME_ATTR_MAP);

        Specification<Game> finalSpec =
                switch (result) {
                    case QueryPlanResult.AlwaysDenied<?> _ -> null;
                    case QueryPlanResult.AlwaysAllowed<?> _ -> baseSpec;
                    case QueryPlanResult.Conditional<Game> c -> baseSpec.and(c.specification());
                };

        if (finalSpec == null) {
            return Window.from(Collections.emptyList(), ignored -> ScrollPosition.keyset(), false);
        }

        return gameRepository.findBy(
                finalSpec,
                query -> query.sortBy(scrollable.sort())
                        .limit(scrollable.limit().max())
                        .scroll(scrollable.position()));
    }

    @Override
    @Transactional(readOnly = true)
    public Window<GameSearchResult> getGames(
            QueryGameRequest request,
            List<GameSortInputGraphQLDto> sort,
            ScrollSubrange subrange,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        // Set viewer ID BEFORE the anonymous substitution below, so anonymous users get null.
        // The viewerUserId is needed by organizedByMe, invitedToMe, and myGames filters.
        boolean needsViewerUserId = Boolean.TRUE.equals(request.getOrganizedByMe())
                || Boolean.TRUE.equals(request.getInvitedToMe())
                || Boolean.TRUE.equals(request.getMyGames());
        if (needsViewerUserId && principal != null) {
            request.setViewerUserId(principal.id());
        }

        if (principal == null) {
            principal = SecurityUtil.getAnonymousUser();
        }

        PermissionPrincipal permPrincipal = SecurityUtil.buildPrincipalWithBlockedIds(principal, blockedUserContext);
        PlanResourcesResult plan = permissionService.planResources(permPrincipal, GAME_RESOURCE_NAME, "read");
        SqlQueryPlanResult cerbosResult = SqlQueryPlanAdapter.toSql(plan, GAME_SQL_ATTR_MAP);

        Set<String> blockedUserIds = blockedUserContext != null ? blockedUserContext.getBlockedUserIds() : Set.of();

        GameQueryBuilder.Result queryResult = GameQueryBuilder.build(request, cerbosResult, blockedUserIds);
        if (queryResult == null) {
            return KeysetWindows.empty();
        }

        KeysetConfig<GameSearchResult> keysetConfig = buildKeysetConfig(sort, request);

        ScrollPosition position = subrange.position().orElse(ScrollPosition.keyset());
        Limit limit = Limit.of(subrange.count().orElse(20));
        Scrollable scrollable = new Scrollable(position, limit, Sort.unsorted());

        return KeysetWindows.execute(
                scrollable,
                keysetConfig,
                (condition, fetchLimit) -> KeysetQueryBuilder.create(entityManager)
                        .sql(queryResult.sql())
                        .keysetCondition(condition)
                        .orderBy(keysetConfig)
                        .limit(fetchLimit)
                        .parameters(queryResult.parameters())
                        .resultClass(GameSearchResult.class)
                        .execute());
    }

    private KeysetConfig<GameSearchResult> buildKeysetConfig(
            List<GameSortInputGraphQLDto> sortInputs, QueryGameRequest request) {
        KeysetConfig.Builder<GameSearchResult> builder = KeysetConfig.builder(GameSearchResult.class);

        if (sortInputs != null) {
            for (GameSortInputGraphQLDto sortInput : sortInputs) {
                GameSortFieldInputGraphQLDto field = (GameSortFieldInputGraphQLDto) sortInput.field();
                Sort.Direction direction = sortInput.direction();

                if (field == GameSortFieldInputGraphQLDto.DISTANCE) {
                    var colBuilder = builder.column("distance", Double.class)
                            .sqlColumn("ST_Distance(l.geo, ST_MakePoint(:lng, :lat)::geography)")
                            .extractor(GameSearchResult::distance);
                    if (direction == Sort.Direction.DESC) {
                        colBuilder.descending();
                    } else {
                        colBuilder.ascending();
                    }
                    colBuilder.done();
                } else if (field == GameSortFieldInputGraphQLDto.START_DATE) {
                    var colBuilder = builder.column("start_date", Instant.class)
                            .sqlColumn("g.start_date")
                            .extractor(GameSearchResult::startDate);
                    if (direction == Sort.Direction.DESC) {
                        colBuilder.descending();
                    } else {
                        colBuilder.ascending();
                    }
                    colBuilder.done();
                }
                // GAME_STATUS sort does not need cursor support
            }
        }

        // Always add ID as tiebreaker
        builder.column("id", Long.class)
                .sqlColumn("g.id")
                .extractor(GameSearchResult::id)
                .ascending()
                .done();

        return builder.build();
    }

    @Override
    @Transactional
    public Game createGame(CreateGameRequest request, PlaygroundPrincipal principal) {
        canUserPerformActionStrict(
                permissionService, principal, GAME_RESOURCE_NAME, null, PlaygroundResourceAction.CREATE, Map::of);

        Game gameToSave = new Game();
        gameToSave.setStartDate(request.getStartDate());
        gameToSave.setSportType(request.getSportType());
        gameToSave.setDescription(request.getDescription());
        gameToSave.setVisibility(request.getVisibility());
        gameToSave.setStatEntryMode(request.getStatEntryMode());

        if (request.getLocation() != null) {
            gameToSave.setLocation(locationService.saveLocation(request.getLocation()));
        }

        Game savedGame = gameRepository.save(gameToSave);

        // Create OWNER membership for the creating user
        GameMember ownerMember = new GameMember();
        ownerMember.setGame(savedGame);
        ownerMember.setUser(playgroundUserRepository.getReferenceById(principal.id()));
        ownerMember.setRole(GameRole.OWNER);
        gameMemberRepository.save(ownerMember);

        // Create sport-specific metadata
        gameMetadataService.createGameMetadata(savedGame, request.getMetadata());

        return savedGame;
    }

    @Override
    @Transactional
    public Game updateGame(UpdateGameRequest request, PlaygroundPrincipal principal) {
        Game game = getGameStrict(request.getId(), principal);
        var ownership = gameOwnershipResolver.resolve(game.getId());
        canUserPerformActionStrict(
                permissionService,
                principal,
                GAME_RESOURCE_NAME,
                game,
                PlaygroundResourceAction.UPDATE,
                ResourceAttributeEnrichers.gameOwnership(ownership.ownerId(), ownership.editorIds()));

        callIfNotOmittedRejectNull(
                request.getStartDate(),
                startDate -> {
                    if (game.getEndDate() != null && startDate.isAfter(game.getEndDate())) {
                        throw new IllegalStateException("start date cannot be after end date");
                    }
                    game.setStartDate(startDate);
                },
                "startDate");

        callIfNotOmitted(request.getEndDate(), endDate -> {
            if (game.getStartDate() != null && endDate != null && endDate.isBefore(game.getStartDate())) {
                throw new IllegalStateException("end date cannot be before start date");
            }
            game.setEndDate(endDate);
        });

        callIfNotOmitted(request.getLocation(), location -> game.setLocation(locationService.saveLocation(location)));

        callIfNotOmitted(request.getMetadata(), metadata -> {
            gameMetadataService.updateGameMetadata(game, metadata);
        });

        // Visibility changes do not affect existing participants or invitees.
        // Changing from PUBLIC to PRIVATE does not remove existing participants or
        // invalidate outstanding invitations. Changing from PRIVATE to PUBLIC/PROTECTED
        // does not cancel invitations; they remain valid but are no longer required for viewing.
        callIfNotOmitted(request.getVisibility(), game::setVisibility);
        callIfNotOmitted(request.getStatEntryMode(), game::setStatEntryMode);
        callIfNotOmitted(request.getDescription(), game::setDescription);

        return gameRepository.save(game);
    }

    @Override
    @Transactional
    public Optional<Game> deleteGame(Long id, PlaygroundPrincipal principal) {
        Optional<Game> game = getGame(id, principal);
        game.ifPresent(foundGame -> {
            var ownership = gameOwnershipResolver.resolve(foundGame.getId());
            canUserPerformActionStrict(
                    permissionService,
                    principal,
                    GAME_RESOURCE_NAME,
                    foundGame,
                    PlaygroundResourceAction.DELETE,
                    ResourceAttributeEnrichers.gameOwnership(ownership.ownerId(), ownership.editorIds()));
            gameRepository.deleteById(id);
        });
        return game;
    }
}
