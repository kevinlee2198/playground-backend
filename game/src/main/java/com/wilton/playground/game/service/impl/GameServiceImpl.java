package com.wilton.playground.game.service.impl;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PermissionService;
import com.wilton.playground.common.security.PlaygroundResourceAction;
import com.wilton.playground.common.security.PlaygroundRole;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.dto.PermissionPrincipal;
import com.wilton.playground.common.security.dto.PermissionResource;
import com.wilton.playground.domain.game.Game;
import com.wilton.playground.domain.game.Player;
import com.wilton.playground.domain.game.TeamInstance;
import com.wilton.playground.domain.search.AbstractFilter;
import com.wilton.playground.domain.search.MultipleItemFilter;
import com.wilton.playground.game.repository.GameRepository;
import com.wilton.playground.game.repository.PlayerRepository;
import com.wilton.playground.game.repository.TeamRepository;
import com.wilton.playground.game.search.SearchableGameField;
import com.wilton.playground.game.service.GameService;
import com.wilton.playground.game.service.dto.GameSaveRequest;
import com.wilton.playground.game.service.dto.TeamInstanceSaveRequest;
import jakarta.persistence.criteria.Join;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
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
import java.util.stream.Collectors;

import static com.wilton.playground.domain.search.FilterToSpecificationConverter.createSpecification;
import static org.springframework.data.jpa.domain.Specification.allOf;

@Service
public class GameServiceImpl implements GameService {
    private final GameRepository gameRepository;
    private final PlayerRepository playerRepository;
    private final TeamRepository teamRepository;
    private final PermissionService permissionService;
    private final ConversionService conversionService;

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
        return gameRepository.findEagerById(id);
    }

    @Override
    public Page<Game> searchGames(List<AbstractFilter<SearchableGameField>> filters, Pageable pageable) {
        List<Specification<Game>> specifications = new ArrayList<>();

        for (AbstractFilter<SearchableGameField> filter : filters) {
            if (SearchableGameField.PLAYER_ID.equals(filter.getField())) {
                specifications.add(joinPlayerId(filter));
            } else {
                specifications.add(createSpecification(filter));
            }
        }
        Specification<Game> finalSpecification = allOf(specifications);
        return gameRepository.findAll(finalSpecification, pageable);
    }

    // todo - im pretty sure this doesn't work yet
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
//            gameToSave = conversionService.convert(gameSaveRequest, Game.class);
        } else {
            gameToSave = getGame(gameSaveRequest.getId())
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

        PermissionResource builder = PermissionResource.builder()
                .kind("game")
                .build();

        PermissionActionsOnResource createActionOnGame = new PermissionActionsOnResource(PermissionResource.builder().kind("game").build(), PlaygroundResourceAction.CREATE);
        PermissionActionsOnResource createActionOnTeamInstance = new PermissionActionsOnResource(PermissionResource.builder().kind("team_instance").build(), PlaygroundResourceAction.CREATE);
        PermissionActionsOnResource thing = new PermissionActionsOnResource(PermissionResource.builder().kind("kevin").build(), PlaygroundResourceAction.CREATE);
        PermissionActionsOnResource thing2 = new PermissionActionsOnResource(PermissionResource.builder().kind("joyce").build(), PlaygroundResourceAction.CREATE);
        PermissionActionsOnResource thing3 = new PermissionActionsOnResource(PermissionResource.builder().kind("chungus").build(), PlaygroundResourceAction.CREATE);


        Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> allowedMap = permissionService.hasPermission(permissionPrincipal, List.of(createActionOnGame, createActionOnTeamInstance, thing, thing2, thing3));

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
        Map<Long, TeamInstance> idToTeamInstance = gameToSave.getTeamInstances()
                .stream()
                .collect(Collectors.toMap(
                        TeamInstance::getId,
                        teamInstance -> teamInstance
                ));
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
                .collect(Collectors.toSet()));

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
                .collect(Collectors.toSet());

        gameToSave.getTeamInstances().removeAll(teamInstancesToRemove);
    }

    @Override
    public void deleteGame(Jwt principal, Long id) {
        gameRepository.deleteById(id);
    }
}
