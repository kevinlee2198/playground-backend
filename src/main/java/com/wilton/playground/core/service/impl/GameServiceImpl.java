package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;
import static com.wilton.playground.common.security.SecurityUtil.convertPlaygroundUserToPermissionPrincipal;
import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmitted;
import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmittedRejectNull;

import com.wilton.playground.common.core.SportType;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.queryplan.AttributeMapping;
import com.wilton.playground.common.security.queryplan.JpaQueryPlanAdapter;
import com.wilton.playground.common.security.queryplan.QueryPlanResult;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.service.geo.LocationService;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.core.service.dto.QueryGameRequest;
import com.wilton.playground.core.service.dto.UpdateGameRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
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

    private static final Map<String, AttributeMapping<Game>> GAME_ATTR_MAP = Map.of(
            "request.resource.attr.game_organizer_id",
            new AttributeMapping.PathMapping<>(root -> root.get("createdBy")));

    private final GameRepository gameRepository;
    private final PermissionService permissionService;
    private final LocationService locationService;
    private final GameMetadataService gameMetadataService;
    private final BlockedUserContext blockedUserContext;

    @Autowired
    public GameServiceImpl(
            GameRepository gameRepository,
            PermissionService permissionService,
            LocationService locationService,
            GameMetadataService gameMetadataService,
            BlockedUserContext blockedUserContext) {
        this.gameRepository = gameRepository;
        this.permissionService = permissionService;
        this.locationService = locationService;
        this.gameMetadataService = gameMetadataService;
        this.blockedUserContext = blockedUserContext;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Game> getGame(Long id, PlaygroundPrincipal principal) {
        Optional<Game> game = gameRepository.findById(id);
        game.ifPresent(value -> canUserPerformActionStrict(
                permissionService, principal, GAME_RESOURCE_NAME, value, PlaygroundResourceAction.READ));
        return game;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Game> getGame(Long id) {
        return gameRepository.findById(id);
    }

    @Override
    @Transactional(readOnly = true)
    public Game getGameStrict(Long id, PlaygroundPrincipal principal) throws ResourceNotFoundException {
        return getGame(id, principal).orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", id));
    }

    @Override
    @Transactional(readOnly = true)
    public Game getGameStrict(Long id) throws ResourceNotFoundException {
        return getGame(id).orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", id));
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Game> getGames(Set<Long> ids, Scrollable scrollable) {
        return gameRepository.findByIdIn(ids, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Game> getGames(QueryGameRequest request, Scrollable scrollable, PlaygroundPrincipal principal) {
        if (principal == null) {
            principal = SecurityUtil.getAnonymousUser();
        }

        Specification<Game> baseSpec = GameSpecificationBuilder.withFilter(request);
        PermissionPrincipal permPrincipal = buildPrincipalWithBlockedIds(principal);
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

        return gameRepository.findBy(finalSpec, query -> query.sortBy(scrollable.sort())
                .limit(scrollable.limit().max())
                .scroll(scrollable.position()));
    }

    @Override
    @Transactional
    public Game createGame(CreateGameRequest request, PlaygroundPrincipal principal) {
        canUserPerformActionStrict(
                permissionService, principal, GAME_RESOURCE_NAME, null, PlaygroundResourceAction.CREATE);

        Game gameToSave = new Game();
        gameToSave.setStartDate(request.getStartDate());
        gameToSave.setSportType(request.getSportType());
        validateSportSubtype(gameToSave.getSportType(), request.getMetadata().getSubtype());
        gameToSave.setVisibility(request.getVisibility());
        gameToSave.setStatEntryMode(request.getStatEntryMode());

        if (request.getLocation() != null) {
            gameToSave.setLocation(locationService.saveLocation(request.getLocation()));
        }

        Game savedGame = gameRepository.save(gameToSave);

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
        Game game = getGameStrict(request.getId());
        canUserPerformActionStrict(
                permissionService,
                principal,
                GAME_RESOURCE_NAME,
                game,
                PlaygroundResourceAction.UPDATE,
                ResourceAttributeEnrichers.gameOrganizer(game.getCreatedBy()));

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

        return gameRepository.save(game);
    }

    @Override
    @Transactional
    public Optional<Game> deleteGame(Long id, PlaygroundPrincipal principal) {
        Optional<Game> game = getGame(id);
        game.ifPresent(foundGame -> {
            canUserPerformActionStrict(
                    permissionService,
                    principal,
                    GAME_RESOURCE_NAME,
                    foundGame,
                    PlaygroundResourceAction.DELETE,
                    ResourceAttributeEnrichers.gameOrganizer(foundGame.getCreatedBy()));
            gameRepository.deleteById(id);
        });
        return game;
    }

    private PermissionPrincipal buildPrincipalWithBlockedIds(PlaygroundPrincipal principal) {
        PermissionPrincipal permPrincipal = convertPlaygroundUserToPermissionPrincipal(principal);
        Set<String> blockedIds = blockedUserContext.getBlockedUserIds(principal.id());
        if (!blockedIds.isEmpty()) {
            return PermissionPrincipal.builder()
                    .id(permPrincipal.getId())
                    .roles(permPrincipal.getRoles())
                    .attributes(Map.of(
                            "blocked_user_ids",
                            PermissionAttribute.listValue(blockedIds.stream()
                                    .map(PermissionAttribute::stringValue)
                                    .toList())))
                    .build();
        }
        return permPrincipal;
    }
}
