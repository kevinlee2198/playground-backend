package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;
import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmitted;
import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmittedRejectNull;
import static com.wilton.playground.core.security.GameVisibilityAttributeMaps.GAME_RESOURCE_NAME;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.SizeException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.repository.keyset.KeysetConfig;
import com.wilton.playground.common.repository.keyset.KeysetQueryBuilder;
import com.wilton.playground.common.repository.keyset.KeysetWindows;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.queryplan.AttributeMapping;
import com.wilton.playground.common.security.queryplan.JpaQueryPlanAdapter;
import com.wilton.playground.common.security.queryplan.QueryPlanResult;
import com.wilton.playground.common.security.queryplan.SqlFragment;
import com.wilton.playground.common.security.queryplan.SqlQueryPlanResult;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.controller.dto.GameSortFieldInputGraphQLDto;
import com.wilton.playground.core.controller.dto.GameSortInputGraphQLDto;
import com.wilton.playground.core.domain.ComingGames;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameChange;
import com.wilton.playground.core.domain.GameChangeAction;
import com.wilton.playground.core.domain.GameKind;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.security.GameVisibilityAttributeMaps;
import com.wilton.playground.core.security.ShareTokens;
import com.wilton.playground.core.service.GameAction;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameAthleteUserIdResolver;
import com.wilton.playground.core.service.GameCommands;
import com.wilton.playground.core.service.GameCommunityAccessLookup;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameLeagueTeams;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.core.service.dto.GameSearchResult;
import com.wilton.playground.core.service.dto.GamesOfFilter;
import com.wilton.playground.core.service.dto.QueryGameRequest;
import com.wilton.playground.core.service.dto.UpdateGameRequest;
import com.wilton.playground.core.service.impl.GameMover.Movement;
import com.wilton.playground.user.service.UserPreferencesService;
import dev.cerbos.sdk.PlanResourcesResult;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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

    private final EntityManager entityManager;
    private final GameRepository gameRepository;
    private final PermissionService permissionService;
    private final GameCreation gameCreation;
    private final GameMetadataService gameMetadataService;
    private final GameOwnershipResolver gameOwnershipResolver;
    private final GameAthleteUserIdResolver gameAthleteUserIdResolver;
    private final GameCommunityAccessLookup communityAccessLookup;
    private final GamePermissionPrincipals gamePermissionPrincipals;
    private final GameAccessSql gameAccessSql;
    private final GameWriteGate gameWriteGate;
    private final UserPreferencesService userPreferencesService;
    private final GameEventPublisher gameEventPublisher;
    private final GameCommands gameCommands;
    private final GameActions gameActions;
    private final GameMover gameMover;
    private final GameAnswers gameAnswers;
    private final GameLeagueTeams gameLeagueTeams;
    private final GroupGames groupGames;
    private final GameChanges gameChanges;

    @Autowired
    GameServiceImpl(
            EntityManager entityManager,
            GameRepository gameRepository,
            PermissionService permissionService,
            GameCreation gameCreation,
            GameMetadataService gameMetadataService,
            GameOwnershipResolver gameOwnershipResolver,
            GameAthleteUserIdResolver gameAthleteUserIdResolver,
            GameCommunityAccessLookup communityAccessLookup,
            GamePermissionPrincipals gamePermissionPrincipals,
            GameAccessSql gameAccessSql,
            GameWriteGate gameWriteGate,
            UserPreferencesService userPreferencesService,
            GameEventPublisher gameEventPublisher,
            GameCommands gameCommands,
            GameActions gameActions,
            GameMover gameMover,
            GameAnswers gameAnswers,
            GameLeagueTeams gameLeagueTeams,
            GroupGames groupGames,
            GameChanges gameChanges) {
        this.entityManager = entityManager;
        this.gameRepository = gameRepository;
        this.permissionService = permissionService;
        this.gameCreation = gameCreation;
        this.gameMetadataService = gameMetadataService;
        this.gameOwnershipResolver = gameOwnershipResolver;
        this.gameAthleteUserIdResolver = gameAthleteUserIdResolver;
        this.communityAccessLookup = communityAccessLookup;
        this.gamePermissionPrincipals = gamePermissionPrincipals;
        this.gameAccessSql = gameAccessSql;
        this.gameWriteGate = gameWriteGate;
        this.userPreferencesService = userPreferencesService;
        this.gameEventPublisher = gameEventPublisher;
        this.gameCommands = gameCommands;
        this.gameActions = gameActions;
        this.gameMover = gameMover;
        this.gameAnswers = gameAnswers;
        this.gameLeagueTeams = gameLeagueTeams;
        this.groupGames = groupGames;
        this.gameChanges = gameChanges;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Game> getGame(Long id, PlaygroundPrincipal principal) {
        return getGame(id, principal, null);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Game> getGame(Long id, PlaygroundPrincipal principal, String token) {
        Optional<Game> game = gameRepository.findById(id);
        if (game.isPresent() && !isReadable(game.get(), principal, token)) {
            SecurityUtil.logDenied(log, principal, GAME_RESOURCE_NAME, id, PlaygroundResourceAction.READ, "NOT_FOUND");
            return Optional.empty();
        }
        return game;
    }

    private void requireReadable(Game game, PlaygroundPrincipal principal) {
        if (!isReadable(game, principal)) {
            throw new AccessDeniedException(
                    "User cannot " + PlaygroundResourceAction.READ + " on " + GAME_RESOURCE_NAME);
        }
    }

    @Override
    public boolean isReadable(Game game, PlaygroundPrincipal principal) {
        return isReadable(game, principal, null);
    }

    @Override
    public boolean isReadable(Game game, PlaygroundPrincipal principal, String token) {
        var ownership = gameOwnershipResolver.resolve(game.getId());
        List<Long> placeUserIds = List.copyOf(gameAthleteUserIdResolver.resolvePlaceUserIds(game.getId()));
        return SecurityUtil.canUserPerformAction(
                permissionService,
                gamePermissionPrincipals.build(principal),
                GAME_RESOURCE_NAME,
                game,
                PlaygroundResourceAction.READ,
                ResourceAttributeEnrichers.withGameScope(
                        ResourceAttributeEnrichers.gameReadContext(
                                ownership.ownerId(),
                                ownership.editorIds(),
                                game.getAudience(),
                                placeUserIds,
                                ShareTokens.matches(game.getShareToken(), token)),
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
        return getGame(id, principal, token)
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
            Long seasonId, GamesOfFilter filter, Scrollable scrollable, PlaygroundPrincipal principal) {
        Specification<Game> games = GameSpecifications.ofSeason(seasonId, filter);
        if (filter.divisionId() != null) {
            games = games.and(
                    GameSpecifications.playedByOneOf(gameLeagueTeams.leagueTeamIdsOfDivision(filter.divisionId())));
        }
        return findPage(games.and(readableBy(principal, Set.of())), scrollable);
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Game> getGamesOfGroup(Long groupId, GamesOfFilter filter, Scrollable scrollable) {
        return findPage(GameSpecifications.ofGroup(groupId, filter), scrollable);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Game> getGamesOfSeasons(
            Collection<Long> seasonIds, Instant from, Instant to, PlaygroundPrincipal principal) {
        if (seasonIds.isEmpty()) {
            return List.of();
        }
        Specification<Game> games = (root, query, cb) ->
                cb.and(root.get("seasonId").in(seasonIds), cb.between(root.get("startDate"), from, to));
        return gameRepository.findBy(
                games.and(readableBy(principal, Set.of())),
                query -> query.sortBy(Sort.by("startDate", "id")).all());
    }

    private Window<Game> findPage(Specification<Game> games, Scrollable scrollable) {
        return gameRepository.findBy(
                games,
                query -> query.sortBy(scrollable.sort())
                        .limit(scrollable.limit().max())
                        .scroll(scrollable.position()));
    }

    private Specification<Game> readableBy(PlaygroundPrincipal principal, Set<Long> linkGrantedGameIds) {
        PermissionPrincipal permPrincipal = gamePermissionPrincipals.build(principal);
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
    @Transactional(readOnly = true)
    public Set<Long> findGamesWithoutNamesAmong(Collection<Long> gameIds, PlaygroundPrincipal viewer) {
        return viewer != null || gameIds.isEmpty() ? Set.of() : gameRepository.findIdsPlannedForTheLinkAmong(gameIds);
    }

    @Override
    public boolean isLinkScoped(QueryGameRequest request, PlaygroundPrincipal principal) {
        return principal != null && request.getUserId() != null;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<GameSearchResult> getGames(
            QueryGameRequest request,
            List<GameSortInputGraphQLDto> sort,
            ScrollSubrange subrange,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        if (principal == null
                && (Boolean.TRUE.equals(request.getExpectsMe())
                        || Boolean.TRUE.equals(request.getResultWaitsForMe()))) {
            return KeysetWindows.empty();
        }
        Long userId = request.getUserId();
        if (userId != null
                && !userPreferencesService
                        .filterGameHistoryVisible(Set.of(userId), principal)
                        .contains(userId)) {
            return KeysetWindows.empty();
        }

        if (principal != null) {
            request.setViewerUserId(principal.id());
            request.setViewerGroupIds(communityAccessLookup.load(principal).memberGroupIds());
        }

        SqlQueryPlanResult cerbosResult = isLinkScoped(request, principal)
                ? gameAccessSql.readableWithTheLinksOfLoggedGamesBy(principal)
                : gameAccessSql.readableBy(principal);

        Set<Long> blockedUserIds =
                BlockedUserContext.orEmpty(blockedUserContext).getBlockedUserIds();

        Optional<GameQueryBuilder.Result> queryResultOpt = GameQueryBuilder.build(
                request, cerbosResult, nearby(request, principal), resultWaits(request, principal), blockedUserIds);
        if (queryResultOpt.isEmpty()) {
            return KeysetWindows.empty();
        }
        GameQueryBuilder.Result queryResult = queryResultOpt.get();

        KeysetConfig<GameSearchResult> keysetConfig = buildKeysetConfig(sort, request);

        ScrollPosition position = subrange.position().orElse(ScrollPosition.keyset());
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Scrollable scrollable = new Scrollable(position, limit, keysetConfig.toSort());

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

    private SqlFragment nearby(QueryGameRequest request, PlaygroundPrincipal principal) {
        if (request.getNearLocation() == null) {
            return null;
        }
        return NearbyGames.readableNear(
                request.getNearLocation(),
                gameAccessSql.wholePlaceReadableBy(principal).condition(),
                Instant.now());
    }

    private SqlFragment resultWaits(QueryGameRequest request, PlaygroundPrincipal principal) {
        if (!Boolean.TRUE.equals(request.getResultWaitsForMe())) {
            return null;
        }
        return ResultsThatWait.forTheViewer(
                gameAccessSql.runBy(principal).condition(),
                communityAccessLookup.load(principal),
                gameLeagueTeams.playsForLeagueTeamIds(principal),
                Instant.now());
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
                            .sqlColumn(NearbyGames.distance())
                            .extractor(GameSearchResult::distance);
                    (direction == Sort.Direction.DESC ? colBuilder.descending() : colBuilder.ascending()).done();
                } else if (field == GameSortFieldInputGraphQLDto.START_DATE) {
                    var colBuilder = builder.column("played_at", Instant.class)
                            .sqlColumn(GameQueryBuilder.PLAYED_AT)
                            .extractor(GameSearchResult::playedAt);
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

        groupGames.requireMayAddTo(request.getGroupId(), principal);
        Game savedGame = gameCreation.create(request, principal.id());
        groupGames.requireMayOpenToOthers(savedGame, principal);
        if (savedGame.getSeasonId() == null && savedGame.getGroupId() == null) {
            gameAnswers.putMakerIn(savedGame, principal.id());
        }
        return savedGame;
    }

    @Override
    @Transactional
    public Game updateGame(UpdateGameRequest request, PlaygroundPrincipal principal) {
        LockedGame locked = gameWriteGate
                .lockForWrite(request.getId(), request.getGroupId().value())
                .orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", request.getId()));
        Game game = locked.game();
        requireReadable(game, principal);
        gameActions.require(Set.of(GameQuestion.ofGame(request.getId(), GameAction.UPDATE)), locked, principal);
        if (request.getVisibility().isPresent()) {
            gameActions.require(
                    Set.of(GameQuestion.ofGame(request.getId(), GameAction.SET_VISIBILITY)), locked, principal);
        }
        callIfNotOmitted(request.getGroupId(), groupId -> groupGames.requireMayMove(locked, groupId, principal));
        if (game.isRecorded()) {
            requireRecordedGameEditable(request);
        }

        GameDetails before = GameDetails.of(game);
        Instant now = Instant.now();
        boolean hadBegun = ComingGames.hasBegun(game, now);
        Movement movement =
                gameMover.move(locked, principal.id(), request.getPlace(), request.getCourt(), request.getLocalStart());

        AtomicBoolean metadataChanged = new AtomicBoolean();
        callIfNotOmittedRejectNull(
                request.getMetadata(),
                metadata -> metadataChanged.set(gameMetadataService.updateGameMetadata(game, metadata)),
                "metadata");

        callIfNotOmittedRejectNull(
                request.getVisibility(),
                visibility -> {
                    GameVisibilityChoices.requireAllowed(game, visibility);
                    game.setVisibility(visibility);
                },
                "visibility");
        callIfNotOmittedRejectNull(
                request.getStatEntryMode(), mode -> changeStatEntryMode(game, mode), "statEntryMode");
        callIfNotOmitted(request.getDescription(), game::setDescription);
        callIfNotOmitted(request.getPlaces(), places -> {
            if (places != null && game.getSeasonId() != null) {
                throw new InvalidRequestException();
            }
            game.setPlaces(places);
        });
        callIfNotOmitted(request.getKind(), kind -> changeKind(game, kind));
        callIfNotOmitted(request.getGroupId(), groupId -> groupGames.move(game, groupId));

        Game saved = gameRepository.save(game);
        if (hadBegun && game.getKind() != before.kind()) {
            gameChanges.record(new GameChange(game.getId(), GameChangeAction.KIND_CHANGED, principal.id(), now));
        }
        if (metadataChanged.get() || !GameDetails.of(game).equals(before)) {
            if (game.getVisibility() != before.visibility()) {
                gameRepository.flush();
                entityManager.refresh(saved);
            }
            Settled settled =
                    gameAnswers.settleAfterAChange(locked, !Objects.equals(game.getPlaces(), before.places()));
            if (!movement.isNews()) {
                gameAnswers.tell(List.of(settled), principal.id());
            }
            gameEventPublisher.pushGameChanged(game.getId());
        }
        return saved;
    }

    private static void changeKind(Game game, GameKind kind) {
        if (kind == null || game.getSeasonId() == null) {
            throw new InputNotAcceptedException();
        }
        game.setKind(kind);
    }

    private static void changeStatEntryMode(Game game, StatEntryMode mode) {
        if (game.getSeasonId() != null) {
            throw new InputNotAcceptedException();
        }
        game.setStatEntryMode(mode);
    }

    private record GameDetails(
            Instant startDate,
            String timeZone,
            Place place,
            GameVisibility visibility,
            StatEntryMode statEntryMode,
            String description,
            Integer places,
            GameKind kind,
            Long groupId) {

        static GameDetails of(Game game) {
            return new GameDetails(
                    game.getStartDate(),
                    game.getTimeZone(),
                    game.getPlace(),
                    game.getVisibility(),
                    game.getStatEntryMode(),
                    game.getDescription(),
                    game.getPlaces(),
                    game.getKind(),
                    game.getGroupId());
        }
    }

    private static void requireRecordedGameEditable(UpdateGameRequest request) {
        if (request.getLocalStart().isPresent()) {
            throw new WrongStateException();
        }
        if (request.getStatEntryMode().isPresent() && request.getStatEntryMode().value() != StatEntryMode.SELF_REPORT) {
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
        LockedGame locked = gameWriteGate
                .lockForWrite(id)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", id));
        requireReadable(locked.game(), principal);
        gameActions.require(Set.of(GameQuestion.ofGame(id, GameAction.DELETE)), locked, principal);
        gameCommands.deleteGames(List.of(locked));
        return id;
    }
}
