package com.wilton.playground.game.service.impl;

import com.cosium.spring.data.jpa.entity.graph.domain2.DynamicEntityGraph;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PermissionService;
import com.wilton.playground.common.security.PlaygroundRole;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.dto.PermissionPrincipal;
import com.wilton.playground.common.util.DefaultUtil;
import com.wilton.playground.domain.EntityUtil;
import com.wilton.playground.domain.game.Game;
import com.wilton.playground.domain.game.Player;
import com.wilton.playground.domain.game.TeamInstance;
import com.wilton.playground.domain.search.AbstractFilter;
import com.wilton.playground.domain.search.MultipleItemFilter;
import com.wilton.playground.domain.search.QueryEntityInformation;
import com.wilton.playground.domain.search.QueryOrder;
import com.wilton.playground.game.repository.GameRepository;
import com.wilton.playground.game.repository.PlayerRepository;
import com.wilton.playground.game.repository.TeamRepository;
import com.wilton.playground.game.search.SearchableGameField;
import com.wilton.playground.game.service.GameService;
import com.wilton.playground.game.service.dto.GameEntityGraphAttribute;
import com.wilton.playground.game.service.dto.GameSaveRequest;
import com.wilton.playground.game.service.dto.TeamInstanceSaveRequest;
import jakarta.persistence.criteria.Join;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static com.wilton.playground.domain.search.FilterToSpecificationConverter.createSpecification;
import static java.util.stream.Collectors.toSet;
import static org.springframework.data.jpa.domain.Specification.allOf;

@Service
public class GameServiceImpl implements GameService {
    private final GameRepository gameRepository;
    private final PlayerRepository playerRepository;
    private final TeamRepository teamRepository;
    private final PermissionService permissionService;
    private final ConversionService conversionService;

    private static final int DEFAULT_PAGE_SIZE = 10;

    @Autowired
    public GameServiceImpl(GameRepository gameRepository, PlayerRepository playerRepository,
                           TeamRepository teamRepository, PermissionService permissionService,
                           ConversionService conversionService) {
        this.gameRepository = gameRepository;
        this.playerRepository = playerRepository;
        this.teamRepository = teamRepository;
        this.permissionService = permissionService;
        this.conversionService = conversionService;
    }

    @Override
    public Optional<Game> getGame(Long id) {
        return gameRepository.findById(id);
    }

    @Override
    public List<Game> getGames(Set<Long> ids) {
        return gameRepository.findAllById(ids);
    }

    @Override
    public Optional<Game> getGame(Long id, Set<GameEntityGraphAttribute> gameEntityGraphAttributes) {
        DynamicEntityGraph.Builder builder = DynamicEntityGraph.loading();
        gameEntityGraphAttributes.forEach(attribute -> builder.addPath(attribute.path()));
        return gameRepository.findById(id, builder.build());
    }

    @Override
    public List<Game> queryGames(QueryEntityInformation<SearchableGameField> queryInformation) {
        List<Specification<Game>> specifications = new ArrayList<>();
        for (AbstractFilter<SearchableGameField> filter : queryInformation.filters()) {
            if (SearchableGameField.PLAYER_ID.equals(filter.getField())) {
                specifications.add(joinPlayerId(filter));
            } else {
                specifications.add(createSpecification(filter));
            }
        }
        Specification<Game> finalSpecification = allOf(specifications);

        Pageable pageable = createPageable(queryInformation.order(), queryInformation.size());

        return gameRepository.findAll(finalSpecification, pageable).toList();
    }

    private Pageable createPageable(List<QueryOrder> orders, Integer limit) {
        List<Sort.Order> sortOrders = new ArrayList<>(orders.stream()
                .map(order -> conversionService.convert(order, Sort.Order.class))
                .toList());
        sortOrders.add(new Sort.Order(Sort.Direction.ASC, SearchableGameField.ID.getField()));

        int pageSize = DefaultUtil.defaultIntLessThan(limit, DEFAULT_PAGE_SIZE);

        return PageRequest.of(0, pageSize, Sort.by(sortOrders));
    }

    // https://stackoverflow.com/questions/66451136/how-to-write-a-spring-boot-jpa-specification-joining-multiple-tables
    private Specification<Game> joinPlayerId(AbstractFilter<SearchableGameField> filter) {
        return (root, query, criteriaBuilder) -> {
            Join<Game, TeamInstance> gameTeamInstanceJoin = root.join("teamInstances");
            Join<TeamInstance, Player> teamInstancePlayerJoin = gameTeamInstanceJoin.join("players");
            return criteriaBuilder.in(teamInstancePlayerJoin.get("id"))
                    .value(((MultipleItemFilter<SearchableGameField>) filter).getValues());
        };
    }

    @Override
    public Game saveGame(Jwt principal, GameSaveRequest gameSaveRequest) {
        Game gameToSave;
        if (gameSaveRequest.getId() == null) {
            return createGame(principal, gameSaveRequest);
        } else {
            gameToSave = getGame(gameSaveRequest.getId(), Set.of(GameEntityGraphAttribute.TEAM_INSTANCES, GameEntityGraphAttribute.PLAYERS))
                    .orElseThrow(() -> new ResourceNotFoundException("game", "id", gameSaveRequest.getId()));
            addGameSaveRequestData(gameToSave, gameSaveRequest);
        }

        Set<Long> teamInstanceIdsThatHaveBeenUpdated = upsertTeamInstanceEntities(gameToSave, gameSaveRequest);
        removeTeamInstances(gameToSave, teamInstanceIdsThatHaveBeenUpdated);
        return gameRepository.save(gameToSave);
    }

    private Game createGame(Jwt principal, GameSaveRequest gameSaveRequest) {
        PermissionPrincipal permissionPrincipal = PermissionPrincipal.builder()
                .id(SecurityUtil.getPrincipalEmail(principal))
                .roles(Collections.singleton(PlaygroundRole.USER))
                .build();

        Game gameToSave = conversionService.convert(gameSaveRequest, Game.class);
        upsertTeamInstanceEntities(gameToSave, gameSaveRequest);
        return gameRepository.save(gameToSave);
    }

    private void addGameSaveRequestData(Game game, GameSaveRequest gameSaveRequest) {
        game.setStartDate(gameSaveRequest.getStartDate());
        game.setEndDate(gameSaveRequest.getEndDate());
        game.setSportType(gameSaveRequest.getSportType());
    }

    private Set<Long> upsertTeamInstanceEntities(Game gameToSave, GameSaveRequest gameSaveRequest) {
        Map<Long, TeamInstance> idToTeamInstance = EntityUtil.convertEntitiesToMapById(gameToSave.getTeamInstances());
        Set<Long> teamInstanceIdsThatHaveBeenUpdated = new HashSet<>();
        for (TeamInstanceSaveRequest saveRequest : gameSaveRequest.getTeamInstanceSaveRequests()) {
            if (saveRequest.getId() == null) {
                TeamInstance teamInstance = new TeamInstance();
                addSaveRequestData(teamInstance, saveRequest, gameToSave);
                gameToSave.getTeamInstances().add(teamInstance);
                continue;
            }
            TeamInstance teamInstance = idToTeamInstance.get(saveRequest.getId());
            if (teamInstance != null) {
                addSaveRequestData(teamInstance, saveRequest, gameToSave);
                gameToSave.getTeamInstances().add(teamInstance);
                teamInstanceIdsThatHaveBeenUpdated.add(teamInstance.getId());
            } else {
                throw new ResourceNotFoundException("team instance", "id", saveRequest.getId());
            }
        }
        return teamInstanceIdsThatHaveBeenUpdated;
    }

    private void addSaveRequestData(TeamInstance teamInstance, TeamInstanceSaveRequest saveRequest, Game game) {
        teamInstance.setName(saveRequest.getName());
        teamInstance.setDescription(saveRequest.getDescription());
        teamInstance.setAttributes(saveRequest.getAttributes());
        teamInstance.setPlayers(saveRequest.getPlayerIds()
                .stream()
                .map(playerRepository::getReferenceById)
                .collect(toSet()));

        if (saveRequest.getTeamId() != null) {
            teamInstance.setTeam(teamRepository.getReferenceById(saveRequest.getTeamId()));
        }
        teamInstance.setGame(game);
    }

    private void removeTeamInstances(Game gameToSave, Set<Long> teamInstanceIdsThatHaveBeenUpdated) {
        Set<TeamInstance> teamInstancesToRemove = gameToSave.getTeamInstances()
                .stream()
                .filter(teamInstance -> teamInstance.getId() != null)
                .filter(teamInstance ->  !teamInstanceIdsThatHaveBeenUpdated.contains(teamInstance.getId()))
                .collect(toSet());

        gameToSave.getTeamInstances().removeAll(teamInstancesToRemove);
    }

    @Override
    public void deleteGame(Jwt principal, Long id) {
        gameRepository.deleteById(id);
    }
}
