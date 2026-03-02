package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;
import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmitted;
import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmittedRejectNull;

import com.wilton.playground.common.core.SportType;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.service.geo.LocationService;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.AbstractConnectionService;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.core.service.dto.QueryGameRequest;
import com.wilton.playground.core.service.dto.UpdateGameRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GameServiceImpl extends AbstractConnectionService<Game, GameServiceImpl.GameFetchQuery>
        implements GameService {
    public static final String GAME_RESOURCE_NAME = "game";

    private final GameRepository gameRepository;
    private final LocationService locationService;
    private final GameMetadataService gameMetadataService;

    @Autowired
    public GameServiceImpl(
            GameRepository gameRepository,
            PermissionService permissionService,
            LocationService locationService,
            GameMetadataService gameMetadataService) {
        super(GAME_RESOURCE_NAME, permissionService);
        this.gameRepository = gameRepository;
        this.locationService = locationService;
        this.gameMetadataService = gameMetadataService;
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
        Specification<Game> spec = GameSpecificationBuilder.withFilter(request);
        GameFetchQuery fetchQuery = new GameFetchQuery(spec, scrollable);
        if (principal == null) {
            principal = SecurityUtil.getAnonymousUser();
        }
        return super.getEntityWithPermissionCheck(fetchQuery, principal);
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

    @Override
    protected Window<Game> fetchFromDb(GameFetchQuery fetchQuery) {
        return gameRepository.findBy(fetchQuery.getSpec(), query -> query.sortBy(fetchQuery.getSort())
                .limit(fetchQuery.getLimit().max())
                .scroll(fetchQuery.getPosition()));
    }

    protected static class GameFetchQuery extends FetchQuery {
        private final Specification<Game> spec;

        protected GameFetchQuery(Specification<Game> spec, Scrollable scrollable) {
            super(scrollable);
            this.spec = spec;
        }

        public Specification<Game> getSpec() {
            return spec;
        }
    }
}
