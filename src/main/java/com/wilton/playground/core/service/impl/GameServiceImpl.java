package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;
import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmitted;
import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmittedRejectNull;

import com.wilton.playground.common.core.GameRole;
import com.wilton.playground.common.core.SportType;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.queryplan.AttributeMapping;
import com.wilton.playground.common.security.queryplan.JpaQueryPlanAdapter;
import com.wilton.playground.common.security.queryplan.QueryPlanResult;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.service.geo.LocationService;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameMember;
import com.wilton.playground.core.repository.GameMemberRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.core.service.dto.QueryGameRequest;
import com.wilton.playground.core.service.dto.UpdateGameRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.BlockedUserContext;
import dev.cerbos.sdk.PlanResourcesResult;
import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GameServiceImpl implements GameService {
    public static final String GAME_RESOURCE_NAME = "game";

    // Temporary approximation: game READ is currently ALWAYS_ALLOWED (both user and anonymous
    // can read), so this mapping is never exercised by planResources. If a CONDITIONAL plan is
    // introduced for game READ, this must be replaced with a proper join to game_member, as
    // createdBy != game_owner_id once ownership transfer is used.
    private static final Map<String, AttributeMapping<Game>> GAME_ATTR_MAP = Map.of(
            "request.resource.attr.game_owner_id", new AttributeMapping.PathMapping<>(root -> root.get("createdBy")));

    private final GameRepository gameRepository;
    private final PermissionService permissionService;
    private final LocationService locationService;
    private final GameMetadataService gameMetadataService;
    private final BlockedUserContext blockedUserContext;
    private final GameOwnershipResolver gameOwnershipResolver;
    private final GameMemberRepository gameMemberRepository;
    private final PlaygroundUserRepository playgroundUserRepository;

    @Autowired
    public GameServiceImpl(
            GameRepository gameRepository,
            PermissionService permissionService,
            LocationService locationService,
            GameMetadataService gameMetadataService,
            BlockedUserContext blockedUserContext,
            GameOwnershipResolver gameOwnershipResolver,
            GameMemberRepository gameMemberRepository,
            PlaygroundUserRepository playgroundUserRepository) {
        this.gameRepository = gameRepository;
        this.permissionService = permissionService;
        this.locationService = locationService;
        this.gameMetadataService = gameMetadataService;
        this.blockedUserContext = blockedUserContext;
        this.gameOwnershipResolver = gameOwnershipResolver;
        this.gameMemberRepository = gameMemberRepository;
        this.playgroundUserRepository = playgroundUserRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Game> getGame(Long id, PlaygroundPrincipal principal) {
        Optional<Game> game = gameRepository.findById(id);
        game.ifPresent(value -> {
            var ownership = gameOwnershipResolver.resolve(value.getId());
            canUserPerformActionStrict(
                    permissionService,
                    principal,
                    GAME_RESOURCE_NAME,
                    value,
                    PlaygroundResourceAction.READ,
                    ResourceAttributeEnrichers.gameOwnership(ownership.ownerId(), ownership.editorIds()));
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
    public Window<Game> getGames(Set<Long> ids, Scrollable scrollable, PlaygroundPrincipal principal) {
        return gameRepository.findByIdIn(ids, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Game> getGames(QueryGameRequest request, Scrollable scrollable, PlaygroundPrincipal principal) {
        // Set viewer ID BEFORE the anonymous substitution below, so anonymous users get null
        if (Boolean.TRUE.equals(request.getOrganizedByMe()) && principal != null) {
            request.setViewerUserId(principal.id());
        }

        if (principal == null) {
            principal = SecurityUtil.getAnonymousUser();
        }

        Specification<Game> baseSpec = GameSpecificationBuilder.withFilter(request);
        PermissionPrincipal permPrincipal = SecurityUtil.buildPrincipalWithBlockedIds(principal, blockedUserContext);
        PlanResourcesResult plan = permissionService.planResources(permPrincipal, GAME_RESOURCE_NAME, "read");
        QueryPlanResult<Game> result = JpaQueryPlanAdapter.toSpecification(plan, GAME_ATTR_MAP);

        Specification<Game> finalSpec =
                switch (result) {
                    case QueryPlanResult.AlwaysDenied<?> denied -> null;
                    case QueryPlanResult.AlwaysAllowed<?> allowed -> baseSpec;
                    case QueryPlanResult.Conditional<Game> c -> baseSpec.and(c.specification());
                };

        if (finalSpec == null) {
            return Window.from(Collections.emptyList(), ignored -> ScrollPosition.offset(), false);
        }

        return gameRepository.findBy(
                finalSpec,
                query -> query.sortBy(scrollable.sort())
                        .limit(scrollable.limit().max())
                        .scroll(scrollable.position()));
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
        validateSportSubtype(gameToSave.getSportType(), request.getMetadata().getSubtype());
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

    private void validateSportSubtype(SportType sportType, SportType.SportSubtype sportSubtype) {
        if (!sportType.getSubtypes().contains(sportSubtype)) {
            throw new IllegalArgumentException("Sport " + sportType + " does not support " + sportSubtype);
        }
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
