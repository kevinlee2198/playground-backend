package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;
import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmitted;
import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmittedRejectNull;
import static com.wilton.playground.core.security.GameVisibilityAttributeMaps.GAME_RESOURCE_NAME;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.domain.geo.Location;
import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.SizeException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.repository.keyset.KeysetConfig;
import com.wilton.playground.common.repository.keyset.KeysetQueryBuilder;
import com.wilton.playground.common.repository.keyset.KeysetWindows;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.SecurityConstants;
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
import com.wilton.playground.common.service.geo.PlaceTimeZones;
import com.wilton.playground.common.shared.Action;
import com.wilton.playground.common.shared.GameRole;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.controller.dto.GameSortFieldInputGraphQLDto;
import com.wilton.playground.core.controller.dto.GameSortInputGraphQLDto;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameMember;
import com.wilton.playground.core.domain.GameOrigin;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.repository.GameInvitationRepository;
import com.wilton.playground.core.repository.GameMediaRepository;
import com.wilton.playground.core.repository.GameMemberRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.IndividualParticipantRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.security.GameVisibilityAttributeMaps;
import com.wilton.playground.core.security.ShareTokens;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameInviteeResolver;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameParticipantUserIdResolver;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.GameWriteGate.GameParentLock;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.core.service.dto.GameSearchResult;
import com.wilton.playground.core.service.dto.QueryGameRequest;
import com.wilton.playground.core.service.dto.UpdateGameRequest;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.UserPreferencesService;
import dev.cerbos.sdk.PlanResourcesResult;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class GameServiceImpl implements GameService {

    private static final Logger log = LoggerFactory.getLogger(GameServiceImpl.class);

    private static final Map<String, AttributeMapping<Game>> GAME_ATTR_MAP =
            GameVisibilityAttributeMaps.forJpa(root -> root, Set.of());

    static final Map<String, SqlAttributeMapping> GAME_SQL_ATTR_MAP = buildGameSqlAttrMap(false);

    static final Map<String, SqlAttributeMapping> GAME_SQL_ATTR_MAP_LINKED = buildGameSqlAttrMap(true);

    private static Map<String, SqlAttributeMapping> buildGameSqlAttrMap(boolean linkScoped) {
        Map<String, SqlAttributeMapping> map = new HashMap<>();

        map.put("request.resource.attr.game_visibility", new SqlAttributeMapping.ColumnMapping("g.visibility"));
        map.put("request.resource.attr.game_origin", new SqlAttributeMapping.ColumnMapping("g.origin"));
        SqlFragment linkAccess = new SqlFragment(linkScoped ? "TRUE" : "FALSE", Map.of());
        map.put(
                GameVisibilityAttributeMaps.LINK_ACCESS,
                new SqlAttributeMapping.SqlFragmentMapping((op, val, prefix) -> {
                    GameVisibilityAttributeMaps.requireEqTrue(op, val);
                    return linkAccess;
                }));

        map.put(
                "request.resource.attr.game_owner_id",
                new SqlAttributeMapping.SqlFragmentMapping((op, val, prefix) -> new SqlFragment(
                        "EXISTS (SELECT 1 FROM game_member gm WHERE gm.game_id = g.id"
                                + " AND gm.role = 'OWNER' AND gm.user_id = :" + prefix + ")",
                        Map.of(prefix, SqlFragment.toLong(val)))));

        map.put(
                "request.resource.attr.game_editor_ids",
                new SqlAttributeMapping.SqlFragmentMapping((op, val, prefix) -> new SqlFragment(
                        "EXISTS (SELECT 1 FROM game_member gm WHERE gm.game_id = g.id"
                                + " AND gm.role = 'EDITOR' AND gm.user_id = :" + prefix + ")",
                        Map.of(prefix, SqlFragment.toLong(val)))));

        map.put(
                "request.resource.attr.game_participant_ids",
                new SqlAttributeMapping.SqlFragmentMapping((op, val, prefix) -> new SqlFragment(
                        "(EXISTS (SELECT 1 FROM team_instance_members tim"
                                + " JOIN team_instance ti ON ti.id = tim.team_instance_id"
                                + " WHERE ti.game_id = g.id AND tim.user_id = :" + prefix + ")"
                                + " OR EXISTS (SELECT 1 FROM individual_participant ip"
                                + " WHERE ip.game_id = g.id AND ip.user_id = :" + prefix + "))",
                        Map.of(prefix, SqlFragment.toLong(val)))));

        map.put(
                "request.resource.attr.game_pending_invitee_ids",
                new SqlAttributeMapping.SqlFragmentMapping((op, val, prefix) -> new SqlFragment(
                        "EXISTS (SELECT 1 FROM game_invitation gi WHERE gi.game_id = g.id"
                                + " AND gi.status = 'PENDING' AND gi.invitee_id = :" + prefix + ")",
                        Map.of(prefix, SqlFragment.toLong(val)))));

        map.put(
                "request.resource.attr.game_accepted_invitee_ids",
                new SqlAttributeMapping.SqlFragmentMapping((op, val, prefix) -> new SqlFragment(
                        "EXISTS (SELECT 1 FROM game_invitation gi WHERE gi.game_id = g.id"
                                + " AND gi.status = 'ACCEPTED' AND gi.invitee_id = :" + prefix + ")",
                        Map.of(prefix, SqlFragment.toLong(val)))));

        map.put("request.resource.attr.game_group_id", new SqlAttributeMapping.SqlFragmentMapping((op, val, prefix) -> {
            List<Long> groupIds = GameVisibilityAttributeMaps.toLongIds(val);
            return groupIds.isEmpty()
                    ? new SqlFragment("FALSE", Map.of())
                    : new SqlFragment("g.group_id IN (:" + prefix + ")", Map.of(prefix, groupIds));
        }));

        map.put(
                "request.resource.attr.game_league_id",
                new SqlAttributeMapping.SqlFragmentMapping((op, val, prefix) -> {
                    List<Long> leagueIds = GameVisibilityAttributeMaps.toLongIds(val);
                    return leagueIds.isEmpty()
                            ? new SqlFragment("FALSE", Map.of())
                            : new SqlFragment("g.league_id IN (:" + prefix + ")", Map.of(prefix, leagueIds));
                }));

        return Map.copyOf(map);
    }

    private final EntityManager entityManager;
    private final GameRepository gameRepository;
    private final PermissionService permissionService;
    private final LocationService locationService;
    private final PlaceTimeZones placeTimeZones;
    private final GameMetadataService gameMetadataService;
    private final GameOwnershipResolver gameOwnershipResolver;
    private final GameMemberRepository gameMemberRepository;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final GameParticipantUserIdResolver gameParticipantUserIdResolver;
    private final GameInviteeResolver gameInviteeResolver;
    private final GamePermissionPrincipals gamePermissionPrincipals;
    private final GameWriteGate gameWriteGate;
    private final UserPreferencesService userPreferencesService;
    private final GameEventPublisher gameEventPublisher;
    private final TeamInstanceRepository teamInstanceRepository;
    private final IndividualParticipantRepository individualParticipantRepository;
    private final GameInvitationRepository gameInvitationRepository;
    private final GameMediaRepository gameMediaRepository;
    private final GameActions gameActions;

    @Autowired
    GameServiceImpl(
            EntityManager entityManager,
            GameRepository gameRepository,
            PermissionService permissionService,
            LocationService locationService,
            PlaceTimeZones placeTimeZones,
            GameMetadataService gameMetadataService,
            GameOwnershipResolver gameOwnershipResolver,
            GameMemberRepository gameMemberRepository,
            PlaygroundUserRepository playgroundUserRepository,
            GameParticipantUserIdResolver gameParticipantUserIdResolver,
            GameInviteeResolver gameInviteeResolver,
            GamePermissionPrincipals gamePermissionPrincipals,
            GameWriteGate gameWriteGate,
            UserPreferencesService userPreferencesService,
            GameEventPublisher gameEventPublisher,
            TeamInstanceRepository teamInstanceRepository,
            IndividualParticipantRepository individualParticipantRepository,
            GameInvitationRepository gameInvitationRepository,
            GameMediaRepository gameMediaRepository,
            GameActions gameActions) {
        this.entityManager = entityManager;
        this.gameRepository = gameRepository;
        this.permissionService = permissionService;
        this.locationService = locationService;
        this.placeTimeZones = placeTimeZones;
        this.gameMetadataService = gameMetadataService;
        this.gameOwnershipResolver = gameOwnershipResolver;
        this.gameMemberRepository = gameMemberRepository;
        this.playgroundUserRepository = playgroundUserRepository;
        this.gameParticipantUserIdResolver = gameParticipantUserIdResolver;
        this.gameInviteeResolver = gameInviteeResolver;
        this.gamePermissionPrincipals = gamePermissionPrincipals;
        this.gameWriteGate = gameWriteGate;
        this.userPreferencesService = userPreferencesService;
        this.gameEventPublisher = gameEventPublisher;
        this.teamInstanceRepository = teamInstanceRepository;
        this.individualParticipantRepository = individualParticipantRepository;
        this.gameInvitationRepository = gameInvitationRepository;
        this.gameMediaRepository = gameMediaRepository;
        this.gameActions = gameActions;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Game> getGame(Long id, PlaygroundPrincipal principal) {
        return findReadable(id, principal, null);
    }

    private Optional<Game> findReadable(Long id, PlaygroundPrincipal principal, String token) {
        Optional<Game> game = gameRepository.findById(id);
        game.ifPresent(value -> {
            if (!isReadable(value, principal, ShareTokens.matches(value.getShareToken(), token))) {
                throw new AccessDeniedException(
                        "User cannot " + PlaygroundResourceAction.READ + " on " + GAME_RESOURCE_NAME);
            }
        });
        return game;
    }

    @Override
    public boolean isReadable(Game game, PlaygroundPrincipal principal) {
        return isReadable(game, principal, false);
    }

    @Override
    public boolean isReadable(Game game, PlaygroundPrincipal principal, boolean linkAccess) {
        PlaygroundPrincipal viewer = SecurityUtil.orAnonymous(principal);
        var ownership = gameOwnershipResolver.resolve(game.getId());
        List<Long> participantUserIds =
                List.copyOf(gameParticipantUserIdResolver.resolveParticipantUserIds(game.getId()));
        var invitees = gameInviteeResolver.resolve(game.getId());
        return SecurityUtil.canUserPerformAction(
                permissionService,
                gamePermissionPrincipals.build(viewer),
                GAME_RESOURCE_NAME,
                game,
                PlaygroundResourceAction.READ,
                ResourceAttributeEnrichers.withGameScope(
                        ResourceAttributeEnrichers.gameReadContext(
                                ownership.ownerId(),
                                ownership.editorIds(),
                                game.getVisibility(),
                                participantUserIds,
                                invitees.pendingInviteeIds(),
                                invitees.acceptedInviteeIds(),
                                game.getOrigin().name(),
                                linkAccess),
                        game.getGroupId(),
                        game.getLeagueId()));
    }

    @Override
    @Transactional(readOnly = true)
    public Game getGameStrict(Long id, PlaygroundPrincipal principal) throws ResourceNotFoundException {
        return getGameStrict(id, principal, null);
    }

    @Override
    @Transactional(readOnly = true)
    public Game getGameStrict(Long id, PlaygroundPrincipal principal, String token) throws ResourceNotFoundException {
        return findReadable(id, principal, token)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", id));
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Game> getGames(Set<Long> ids, Scrollable scrollable, PlaygroundPrincipal principal) {
        return getGames(ids, scrollable, principal, Set.of());
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Game> getGames(
            Set<Long> ids, Scrollable scrollable, PlaygroundPrincipal principal, Set<Long> linkGrantedGameIds) {
        if (ids.isEmpty()) {
            return Window.from(Collections.emptyList(), ignored -> ScrollPosition.keyset(), false);
        }

        Specification<Game> games = (root, query, cb) -> root.get("id").in(ids);
        return findPage(games.and(readableBy(principal, linkGrantedGameIds)), scrollable);
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Game> getGamesOfSeason(
            Long seasonId, GameStatus status, Scrollable scrollable, PlaygroundPrincipal principal) {
        Specification<Game> ofSeason = (root, query, cb) -> cb.equal(root.get("seasonId"), seasonId);
        Specification<Game> games =
                status == null ? ofSeason : ofSeason.and((root, query, cb) -> cb.equal(root.get("gameStatus"), status));
        return findPage(games.and(readableBy(principal, Set.of())), scrollable);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Game> getGamesOfLeague(Long leagueId, Instant from, Instant to, PlaygroundPrincipal principal) {
        Specification<Game> games = (root, query, cb) ->
                cb.and(cb.equal(root.get("leagueId"), leagueId), cb.between(root.get("startDate"), from, to));
        return gameRepository.findBy(
                games.and(readableBy(principal, Set.of())),
                query -> query.project("location")
                        .sortBy(Sort.by("startDate", "id"))
                        .all());
    }

    private Window<Game> findPage(Specification<Game> games, Scrollable scrollable) {
        return gameRepository.findBy(
                games,
                query -> query.sortBy(scrollable.sort())
                        .limit(scrollable.limit().max())
                        .scroll(scrollable.position()));
    }

    private Specification<Game> readableBy(PlaygroundPrincipal principal, Set<Long> linkGrantedGameIds) {
        PermissionPrincipal permPrincipal = gamePermissionPrincipals.build(SecurityUtil.orAnonymous(principal));
        PlanResourcesResult plan = permissionService.planResources(permPrincipal, GAME_RESOURCE_NAME, "read");
        Map<String, AttributeMapping<Game>> attrMap = linkGrantedGameIds.isEmpty()
                ? GAME_ATTR_MAP
                : GameVisibilityAttributeMaps.forJpa(root -> root, linkGrantedGameIds);
        QueryPlanResult<Game> result = JpaQueryPlanAdapter.toSpecification(plan, attrMap);

        return switch (result) {
            case QueryPlanResult.AlwaysDenied<?> _ -> (_, _, cb) -> cb.disjunction();
            case QueryPlanResult.AlwaysAllowed<?> _ -> (_, _, cb) -> cb.conjunction();
            case QueryPlanResult.Conditional<Game> c -> c.specification();
        };
    }

    @Override
    @Transactional(readOnly = true)
    public Set<Long> findLinkedGameIds(Collection<String> tokens) {
        if (tokens.isEmpty()) {
            return Set.of();
        }
        return Set.copyOf(gameRepository.findLinkedGameIds(tokens));
    }

    @Override
    public boolean isLinkScoped(QueryGameRequest request, PlaygroundPrincipal principal) {
        return isSignedIn(principal) && request.getUserId() != null;
    }

    private static boolean isSignedIn(PlaygroundPrincipal principal) {
        return principal != null && !SecurityConstants.ANONYMOUS_USER_ID.equals(principal.id());
    }

    @Override
    @Transactional(readOnly = true)
    public Window<GameSearchResult> getGames(
            QueryGameRequest request,
            List<GameSortInputGraphQLDto> sort,
            ScrollSubrange subrange,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        Long userId = request.getUserId();
        if (userId != null
                && !userPreferencesService
                        .filterGameHistoryVisible(Set.of(userId), principal)
                        .contains(userId)) {
            return KeysetWindows.empty();
        }

        Map<String, SqlAttributeMapping> sqlAttrMap =
                isLinkScoped(request, principal) ? GAME_SQL_ATTR_MAP_LINKED : GAME_SQL_ATTR_MAP;
        if (isSignedIn(principal)) {
            request.setViewerUserId(principal.id());
        }
        principal = SecurityUtil.orAnonymous(principal);

        PermissionPrincipal permPrincipal = gamePermissionPrincipals.build(principal);
        PlanResourcesResult plan = permissionService.planResources(permPrincipal, GAME_RESOURCE_NAME, "read");
        SqlQueryPlanResult cerbosResult = SqlQueryPlanAdapter.toSql(plan, sqlAttrMap);

        Set<Long> blockedUserIds =
                BlockedUserContext.orEmpty(blockedUserContext).getBlockedUserIds();

        Optional<GameQueryBuilder.Result> queryResultOpt =
                GameQueryBuilder.build(request, cerbosResult, blockedUserIds);
        if (queryResultOpt.isEmpty()) {
            return KeysetWindows.empty();
        }
        GameQueryBuilder.Result queryResult = queryResultOpt.get();

        KeysetConfig<GameSearchResult> keysetConfig = buildKeysetConfig(sort, request);

        ScrollPosition position = subrange.position().orElse(ScrollPosition.keyset());
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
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
                    (direction == Sort.Direction.DESC ? colBuilder.descending() : colBuilder.ascending()).done();
                } else if (field == GameSortFieldInputGraphQLDto.START_DATE) {
                    var colBuilder = builder.column("start_date", Instant.class)
                            .sqlColumn("g.start_date")
                            .extractor(GameSearchResult::startDate);
                    (direction == Sort.Direction.DESC ? colBuilder.descending() : colBuilder.ascending()).done();
                }
            }
        }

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

        if (request.getRequestId() != null) {
            Optional<Game> created =
                    gameRepository.findByCreatedByAndCreateRequestId(principal.id(), request.getRequestId());
            if (created.isPresent()) {
                return getGameStrict(created.get().getId(), principal);
            }
        }

        Location place = request.getLocation() == null ? null : locationService.saveLocation(request.getLocation());
        String timeZone = placeTimeZones.zoneOf(place, request.getTimeZone());
        Instant startDate = momentOf(request.getLocalStart(), timeZone);

        Game gameToSave = new Game();
        gameToSave.setLocation(place);
        gameToSave.setTimeZone(timeZone);
        gameToSave.setStartDate(startDate);
        gameToSave.setEndDate(request.getDuration() == null ? null : startDate.plus(request.getDuration()));
        gameToSave.setSportType(request.getSportType());
        gameToSave.setDescription(request.getDescription());
        gameToSave.setVisibility(request.getVisibility());
        gameToSave.setStatEntryMode(request.getStatEntryMode());
        gameToSave.setLeagueId(request.getLeagueId());
        gameToSave.setSeasonId(request.getSeasonId());
        gameToSave.setGroupId(request.getGroupId());
        gameToSave.setSourceSeriesId(request.getSourceSeriesId());
        gameToSave.setSourceOccurrenceDate(request.getSourceOccurrenceDate());
        gameToSave.setCreateRequestId(request.getRequestId());

        Game savedGame = gameRepository.save(gameToSave);

        GameMember ownerMember = new GameMember();
        ownerMember.setGame(savedGame);
        ownerMember.setUser(playgroundUserRepository.getReferenceById(principal.id()));
        ownerMember.setRole(GameRole.OWNER);
        gameMemberRepository.save(ownerMember);

        gameMetadataService.createGameMetadata(savedGame, request.getMetadata());

        log.info("Game {} created", savedGame.getId());
        return savedGame;
    }

    @Override
    @Transactional
    public Game updateGame(UpdateGameRequest request, PlaygroundPrincipal principal) {
        GameParentLock parentLock = gameWriteGate.lockParentsOf(List.of(request.getId()));
        Game locked = gameRepository
                .findWithLockById(request.getId())
                .orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", request.getId()));
        parentLock.requireCovers(locked);
        Game game = getGameStrict(request.getId(), principal);
        gameActions.require(Set.of(GameQuestion.ofGame(request.getId(), Action.UPDATE)), locked, parentLock, principal);
        if (game.isRecorded()) {
            requireRecordedGameEditable(game, request);
        }

        GameDetails before = GameDetails.of(game);
        callIfNotOmitted(
                request.getLocation(),
                location -> moveTo(game, location == null ? null : locationService.saveLocation(location)));
        callIfNotOmittedRejectNull(
                request.getLocalStart(),
                localStart -> changeStart(game, momentOf(localStart, game.getTimeZone())),
                "localStart");

        AtomicBoolean metadataChanged = new AtomicBoolean();
        callIfNotOmittedRejectNull(
                request.getMetadata(),
                metadata -> metadataChanged.set(gameMetadataService.updateGameMetadata(game, metadata)),
                "metadata");

        callIfNotOmittedRejectNull(
                request.getVisibility(),
                visibility -> {
                    if (game.getOrigin() == GameOrigin.LOGGED
                            && game.getVisibility() == GameVisibility.PUBLIC
                            && visibility == GameVisibility.PRIVATE) {
                        gameRepository.rotateShareToken(game.getId(), ShareTokens.newToken());
                    }
                    game.setVisibility(visibility);
                },
                "visibility");
        callIfNotOmittedRejectNull(request.getStatEntryMode(), game::setStatEntryMode, "statEntryMode");
        callIfNotOmitted(request.getDescription(), game::setDescription);

        Game saved = gameRepository.save(game);
        if (metadataChanged.get() || !GameDetails.of(game).equals(before)) {
            gameEventPublisher.pushGameChanged(game.getId());
        }
        return saved;
    }

    private void moveTo(Game game, Location place) {
        String before = game.getTimeZone();
        String after = placeTimeZones.zoneOf(place).orElse(before);
        game.setLocation(place);
        game.setTimeZone(after);
        if (game.getGameStatus() == GameStatus.SCHEDULED && !after.equals(before)) {
            if (game.getEndDate() != null) {
                game.setEndDate(sameClockTime(game.getEndDate(), before, after));
            }
            changeStart(game, sameClockTime(game.getStartDate(), before, after));
        }
    }

    private static void changeStart(Game game, Instant startDate) {
        if (game.getEndDate() != null && startDate.isAfter(game.getEndDate())) {
            throw new InputNotAcceptedException();
        }
        game.setStartDate(startDate);
    }

    private static Instant sameClockTime(Instant moment, String before, String after) {
        return momentOf(LocalDateTime.ofInstant(moment, ZoneId.of(before)), after);
    }

    private static Instant momentOf(LocalDateTime clockTime, String timeZone) {
        return clockTime.atZone(ZoneId.of(timeZone)).toInstant();
    }

    private record GameDetails(
            Instant startDate,
            String timeZone,
            Long locationId,
            GameVisibility visibility,
            StatEntryMode statEntryMode,
            String description) {

        static GameDetails of(Game game) {
            return new GameDetails(
                    game.getStartDate(),
                    game.getTimeZone(),
                    game.getLocation() == null ? null : game.getLocation().getId(),
                    game.getVisibility(),
                    game.getStatEntryMode(),
                    game.getDescription());
        }
    }

    private static void requireRecordedGameEditable(Game game, UpdateGameRequest request) {
        if (request.getLocalStart().isPresent()) {
            throw new WrongStateException();
        }
        if (request.getStatEntryMode().isPresent() && request.getStatEntryMode().value() != StatEntryMode.SELF_REPORT) {
            throw new WrongStateException();
        }
        if (game.getOrigin() == GameOrigin.LOGGED
                && request.getVisibility().isPresent()
                && !LoggedGameRules.ALLOWED_VISIBILITIES.contains(
                        request.getVisibility().value())) {
            throw new WrongStateException();
        }
        if (request.getDescription().isPresent()
                && request.getDescription().value().length() > LoggedGameRules.MAX_DESCRIPTION_LENGTH) {
            throw new SizeException();
        }
    }

    @Override
    @Transactional
    public Long deleteGame(Long id, PlaygroundPrincipal principal) {
        GameParentLock parentLock = gameWriteGate.lockParentsOf(List.of(id));
        Game locked = gameRepository
                .findWithLockById(id)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", id));
        parentLock.requireCovers(locked);
        teamInstanceRepository.findWithLockByGame_IdOrderByIdAsc(id);
        individualParticipantRepository.findWithLockByGame_IdOrderByIdAsc(id);
        gameInvitationRepository.findWithLockByGame_IdOrderByIdAsc(id);
        gameMediaRepository.findWithLockByGame_IdOrderByIdAsc(id);
        getGameStrict(id, principal);
        gameActions.require(Set.of(GameQuestion.ofGame(id, Action.DELETE)), locked, parentLock, principal);
        gameRepository.deleteById(id);
        return id;
    }
}
