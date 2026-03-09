package com.wilton.playground.core.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.controller.dto.error.GameNotFoundError;
import com.wilton.playground.common.controller.dto.error.InvalidParticipantTypeError;
import com.wilton.playground.common.controller.dto.error.ParticipantNotFoundError;
import com.wilton.playground.common.controller.dto.error.PlayerNotFoundError;
import com.wilton.playground.common.controller.dto.error.TeamInstanceNotFoundError;
import com.wilton.playground.common.core.SportType;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.core.controller.dto.AddGameParticipantInputGraphQLDto;
import com.wilton.playground.core.controller.dto.AddGameParticipantResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.AddGameParticipantsInputGraphQLDto;
import com.wilton.playground.core.controller.dto.AddGameParticipantsResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.AddPlayerToTeamInstanceInputGraphQLDto;
import com.wilton.playground.core.controller.dto.AddPlayerToTeamInstanceResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.AddPlayersToTeamInstanceInputGraphQLDto;
import com.wilton.playground.core.controller.dto.AddPlayersToTeamInstanceResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.GameParticipantGraphQLDto;
import com.wilton.playground.core.controller.dto.IndividualParticipantGraphQLDto;
import com.wilton.playground.core.controller.dto.PlayerGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveGameParticipantInputGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveGameParticipantResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveGameParticipantsInputGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveGameParticipantsResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.RemovePlayerFromTeamInstanceInputGraphQLDto;
import com.wilton.playground.core.controller.dto.RemovePlayerFromTeamInstanceResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.RemovePlayersFromTeamInstanceInputGraphQLDto;
import com.wilton.playground.core.controller.dto.RemovePlayersFromTeamInstanceResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.TeamInstanceGraphQLDto;
import com.wilton.playground.core.controller.dto.UpdateGameParticipantInputGraphQLDto;
import com.wilton.playground.core.controller.dto.UpdateGameParticipantResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.UpdateGameParticipantsInputGraphQLDto;
import com.wilton.playground.core.controller.dto.UpdateGameParticipantsResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.BasketballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.FootballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.TennisParticipantMetadataGraphQLDto;
import com.wilton.playground.core.domain.BasketballIndividualMetadata;
import com.wilton.playground.core.domain.BasketballTeamMetadata;
import com.wilton.playground.core.domain.FootballIndividualMetadata;
import com.wilton.playground.core.domain.FootballTeamMetadata;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.IndividualParticipantMetadataEntity;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.domain.TeamParticipantMetadataEntity;
import com.wilton.playground.core.domain.TennisIndividualMetadata;
import com.wilton.playground.core.domain.TennisTeamMetadata;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.ParticipantMetadataService;
import com.wilton.playground.core.service.PlayerService;
import com.wilton.playground.core.service.dto.CreateIndividualParticipantRequest;
import com.wilton.playground.core.service.dto.CreateTeamInstanceRequest;
import com.wilton.playground.core.service.dto.UpdateIndividualParticipantRequest;
import com.wilton.playground.core.service.dto.UpdateTeamInstanceRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.service.BlockedUserContext;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class GameParticipantController {
    private static final Logger log = LoggerFactory.getLogger(GameParticipantController.class);

    private final GameParticipantService gameParticipantService;
    private final GameService gameService;
    private final PlayerService playerService;
    private final ParticipantMetadataService participantMetadataService;
    private final ConversionService conversionService;
    private final BlockedUserContext blockedUserContext;

    @Autowired
    public GameParticipantController(
            GameParticipantService gameParticipantService,
            GameService gameService,
            PlayerService playerService,
            ParticipantMetadataService participantMetadataService,
            ConversionService conversionService,
            BlockedUserContext blockedUserContext) {
        this.gameParticipantService = gameParticipantService;
        this.gameService = gameService;
        this.playerService = playerService;
        this.participantMetadataService = participantMetadataService;
        this.conversionService = conversionService;
        this.blockedUserContext = blockedUserContext;
    }

    @SchemaMapping(typeName = "Game", field = "participants")
    public Window<GameParticipantGraphQLDto> participants(
            GameGraphQLDto game, ScrollSubrange subrange, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        ScrollPosition position = GraphQLScrollUtil.defaultScrollPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Sort sort = Sort.by("id").ascending();

        Scrollable scrollable = new Scrollable(position, limit, sort);

        if (SportType.ParticipationType.TEAM == game.getSportSubtype().getParticipationType()) {
            Window<TeamInstance> teamInstances =
                    gameParticipantService.getTeamInstancesByGameId(game.getId(), scrollable, principal);
            return teamInstances.map(teamInstance -> {
                TeamInstanceGraphQLDto dto = conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class);
                dto.setSportType(game.getSportType());
                return dto;
            });
        } else {
            Window<IndividualParticipant> individuals =
                    gameParticipantService.getIndividualParticipantsByGameId(game.getId(), scrollable, principal);
            return individuals.map(i -> {
                IndividualParticipantGraphQLDto dto =
                        conversionService.convert(i, IndividualParticipantGraphQLDto.class);
                dto.setSportType(game.getSportType());
                return dto;
            });
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object addGameParticipant(
            @Argument AddGameParticipantInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            GameParticipantGraphQLDto participant;
            if (input.individual() != null) {
                CreateIndividualParticipantRequest request =
                        conversionService.convert(input.individual(), CreateIndividualParticipantRequest.class);
                IndividualParticipant individualParticipant =
                        gameParticipantService.createIndividualParticipant(request, principal);
                IndividualParticipantGraphQLDto dto =
                        conversionService.convert(individualParticipant, IndividualParticipantGraphQLDto.class);
                dto.setSportType(getSportType(input.individual().gameId(), principal));
                participant = dto;
            } else {
                CreateTeamInstanceRequest request =
                        conversionService.convert(input.teamInstance(), CreateTeamInstanceRequest.class);
                TeamInstance teamInstance = gameParticipantService.createTeamInstance(request, principal);
                TeamInstanceGraphQLDto dto = conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class);
                dto.setSportType(getSportType(input.teamInstance().gameId(), principal));
                participant = dto;
            }
            AddGameParticipantResponseGraphQLDto response = new AddGameParticipantResponseGraphQLDto();
            response.setParticipant(participant);
            return response;
        } catch (ResourceNotFoundException e) {
            return mapParticipantResourceNotFound(e);
        } catch (IllegalArgumentException e) {
            return new InvalidParticipantTypeError(e.getMessage());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object addGameParticipants(
            @Argument AddGameParticipantsInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            List<GameParticipantGraphQLDto> participants = new ArrayList<>();

            if (input.teamInstances() != null) {
                SportType sportType = getSportType(input.teamInstances().gameId(), principal);
                List<CreateTeamInstanceRequest> requests = input.teamInstances().teamInstances().stream()
                        .map(dto -> conversionService.convert(dto, CreateTeamInstanceRequest.class))
                        .peek(req -> req.setGameId(input.teamInstances().gameId()))
                        .toList();
                List<TeamInstance> teamInstances = gameParticipantService.createTeamInstances(requests, principal);
                teamInstances.stream()
                        .map(savedTeamInstance -> {
                            TeamInstanceGraphQLDto dto =
                                    conversionService.convert(savedTeamInstance, TeamInstanceGraphQLDto.class);
                            dto.setSportType(sportType);
                            return (GameParticipantGraphQLDto) dto;
                        })
                        .forEach(participants::add);
            } else {
                SportType sportType = getSportType(input.individuals().gameId(), principal);
                List<CreateIndividualParticipantRequest> requests = input.individuals().playerIds().stream()
                        .map(playerId -> {
                            CreateIndividualParticipantRequest request = new CreateIndividualParticipantRequest();
                            request.setPlayerId(playerId);
                            request.setGameId(input.individuals().gameId());
                            return request;
                        })
                        .toList();
                for (CreateIndividualParticipantRequest request : requests) {
                    IndividualParticipant individualParticipant =
                            gameParticipantService.createIndividualParticipant(request, principal);
                    IndividualParticipantGraphQLDto dto =
                            conversionService.convert(individualParticipant, IndividualParticipantGraphQLDto.class);
                    dto.setSportType(sportType);
                    participants.add(dto);
                }
            }
            AddGameParticipantsResponseGraphQLDto response = new AddGameParticipantsResponseGraphQLDto();
            response.setParticipants(participants);
            return response;
        } catch (ResourceNotFoundException e) {
            return mapParticipantResourceNotFound(e);
        } catch (IllegalArgumentException e) {
            return new InvalidParticipantTypeError(e.getMessage());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object updateGameParticipant(
            @Argument UpdateGameParticipantInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            GameParticipantGraphQLDto participant = null;

            if (input.teamInstance() != null) {
                UpdateTeamInstanceRequest request =
                        conversionService.convert(input.teamInstance(), UpdateTeamInstanceRequest.class);
                TeamInstance teamInstance = gameParticipantService.updateTeamInstance(request, principal);
                TeamInstanceGraphQLDto dto = conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class);
                dto.setSportType(getSportType(teamInstance.getGame().getId(), principal));
                participant = dto;
            } else if (input.individual() != null) {
                UpdateIndividualParticipantRequest request =
                        conversionService.convert(input.individual(), UpdateIndividualParticipantRequest.class);
                IndividualParticipant individualParticipant =
                        gameParticipantService.updateIndividualParticipant(request, principal);
                IndividualParticipantGraphQLDto dto =
                        conversionService.convert(individualParticipant, IndividualParticipantGraphQLDto.class);
                dto.setSportType(getSportType(individualParticipant.getGame().getId(), principal));
                participant = dto;
            }
            UpdateGameParticipantResponseGraphQLDto response = new UpdateGameParticipantResponseGraphQLDto();
            response.setParticipant(participant);
            return response;
        } catch (ResourceNotFoundException e) {
            return mapUpdateParticipantResourceNotFound(e);
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object updateGameParticipants(
            @Argument UpdateGameParticipantsInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            List<GameParticipantGraphQLDto> participants = new ArrayList<>();

            if (input.teamInstances() != null) {
                List<UpdateTeamInstanceRequest> requests = input.teamInstances().teamInstances().stream()
                        .map(dto -> conversionService.convert(dto, UpdateTeamInstanceRequest.class))
                        .toList();
                List<TeamInstance> savedTeamInstances = gameParticipantService.updateTeamInstances(requests, principal);
                Set<Long> gameIds = savedTeamInstances.stream()
                        .map(ti -> ti.getGame().getId())
                        .collect(Collectors.toSet());
                Map<Long, SportType> sportTypes = getSportTypes(gameIds, principal);
                savedTeamInstances.stream()
                        .map(savedTeamInstance -> {
                            TeamInstanceGraphQLDto dto =
                                    conversionService.convert(savedTeamInstance, TeamInstanceGraphQLDto.class);
                            dto.setSportType(
                                    sportTypes.get(savedTeamInstance.getGame().getId()));
                            return (GameParticipantGraphQLDto) dto;
                        })
                        .forEach(participants::add);
            } else if (input.individuals() != null) {
                List<UpdateIndividualParticipantRequest> requests = input.individuals().individuals().stream()
                        .map(dto -> conversionService.convert(dto, UpdateIndividualParticipantRequest.class))
                        .toList();
                List<IndividualParticipant> savedParticipants =
                        gameParticipantService.updateIndividualParticipants(requests, principal);
                Set<Long> gameIds = savedParticipants.stream()
                        .map(ip -> ip.getGame().getId())
                        .collect(Collectors.toSet());
                Map<Long, SportType> sportTypes = getSportTypes(gameIds, principal);
                savedParticipants.stream()
                        .map(savedParticipant -> {
                            IndividualParticipantGraphQLDto dto =
                                    conversionService.convert(savedParticipant, IndividualParticipantGraphQLDto.class);
                            dto.setSportType(
                                    sportTypes.get(savedParticipant.getGame().getId()));
                            return (GameParticipantGraphQLDto) dto;
                        })
                        .forEach(participants::add);
            }
            UpdateGameParticipantsResponseGraphQLDto response = new UpdateGameParticipantsResponseGraphQLDto();
            response.setParticipants(participants);
            return response;
        } catch (ResourceNotFoundException e) {
            return mapUpdateParticipantResourceNotFound(e);
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object addPlayerToTeamInstance(
            @Argument AddPlayerToTeamInstanceInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            TeamInstance teamInstance =
                    gameParticipantService.addPlayerToTeamInstance(input.teamInstanceId(), input.playerId(), principal);
            TeamInstanceGraphQLDto dto = conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class);
            dto.setSportType(getSportType(teamInstance.getGame().getId(), principal));
            AddPlayerToTeamInstanceResponseGraphQLDto response = new AddPlayerToTeamInstanceResponseGraphQLDto();
            response.setTeamInstance(dto);
            return response;
        } catch (ResourceNotFoundException e) {
            return switch (e.getResourceName()) {
                case "team-instance" -> new TeamInstanceNotFoundError(e.getMessage(), (Long) e.getFieldValue());
                case "player" -> new PlayerNotFoundError(e.getMessage(), (Long) e.getFieldValue(), null);
                default -> throw e;
            };
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object addPlayersToTeamInstance(
            @Argument AddPlayersToTeamInstanceInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            TeamInstance teamInstance = gameParticipantService.addPlayersToTeamInstance(
                    input.teamInstanceId(), input.playerIds(), principal);
            TeamInstanceGraphQLDto dto = conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class);
            dto.setSportType(getSportType(teamInstance.getGame().getId(), principal));
            AddPlayersToTeamInstanceResponseGraphQLDto response = new AddPlayersToTeamInstanceResponseGraphQLDto();
            response.setTeamInstance(dto);
            return response;
        } catch (ResourceNotFoundException e) {
            return switch (e.getResourceName()) {
                case "team-instance" -> new TeamInstanceNotFoundError(e.getMessage(), (Long) e.getFieldValue());
                case "player" -> new PlayerNotFoundError(e.getMessage(), (Long) e.getFieldValue(), null);
                default -> throw e;
            };
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object removePlayerFromTeamInstance(
            @Argument RemovePlayerFromTeamInstanceInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            TeamInstance teamInstance = gameParticipantService.removePlayerFromTeamInstance(
                    input.teamInstanceId(), input.playerId(), principal);
            TeamInstanceGraphQLDto dto = conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class);
            dto.setSportType(getSportType(teamInstance.getGame().getId(), principal));
            RemovePlayerFromTeamInstanceResponseGraphQLDto response =
                    new RemovePlayerFromTeamInstanceResponseGraphQLDto();
            response.setTeamInstance(dto);
            return response;
        } catch (ResourceNotFoundException e) {
            return switch (e.getResourceName()) {
                case "team-instance" -> new TeamInstanceNotFoundError(e.getMessage(), (Long) e.getFieldValue());
                case "player" -> new PlayerNotFoundError(e.getMessage(), (Long) e.getFieldValue(), null);
                default -> throw e;
            };
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object removePlayersFromTeamInstance(
            @Argument RemovePlayersFromTeamInstanceInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            TeamInstance teamInstance = gameParticipantService.removePlayersFromTeamInstance(
                    input.teamInstanceId(), input.playerIds(), principal);
            TeamInstanceGraphQLDto dto = conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class);
            dto.setSportType(getSportType(teamInstance.getGame().getId(), principal));
            RemovePlayersFromTeamInstanceResponseGraphQLDto response =
                    new RemovePlayersFromTeamInstanceResponseGraphQLDto();
            response.setTeamInstance(dto);
            return response;
        } catch (ResourceNotFoundException e) {
            return switch (e.getResourceName()) {
                case "team-instance" -> new TeamInstanceNotFoundError(e.getMessage(), (Long) e.getFieldValue());
                case "player" -> new PlayerNotFoundError(e.getMessage(), (Long) e.getFieldValue(), null);
                default -> throw e;
            };
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object removeGameParticipant(
            @Argument RemoveGameParticipantInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Long id = null;
            if (input.individual() != null) {
                Optional<IndividualParticipant> deleted = gameParticipantService.deleteIndividualParticipant(
                        input.individual().id(), principal);
                if (deleted.isPresent()) {
                    id = deleted.get().getId();
                }
            } else {
                Optional<TeamInstance> deleted = gameParticipantService.deleteTeamInstance(
                        input.teamInstance().id(), principal);
                if (deleted.isPresent()) {
                    id = deleted.get().getId();
                }
            }
            RemoveGameParticipantResponseGraphQLDto response = new RemoveGameParticipantResponseGraphQLDto();
            response.setId(id);
            return response;
        } catch (ResourceNotFoundException e) {
            return switch (e.getResourceName()) {
                case "game" -> new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
                default -> new ParticipantNotFoundError(e.getMessage(), (Long) e.getFieldValue());
            };
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object removeGameParticipants(
            @Argument RemoveGameParticipantsInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            List<Long> ids = new ArrayList<>();

            if (input.individuals() != null) {
                List<IndividualParticipant> deleted = gameParticipantService.deleteIndividualParticipants(
                        input.individuals().ids(), principal);
                ids.addAll(deleted.stream().map(IndividualParticipant::getId).toList());
            } else {
                List<TeamInstance> deleted = gameParticipantService.deleteTeamInstances(
                        input.teamInstances().ids(), principal);
                ids.addAll(deleted.stream().map(TeamInstance::getId).toList());
            }
            RemoveGameParticipantsResponseGraphQLDto response = new RemoveGameParticipantsResponseGraphQLDto();
            response.setIds(ids);
            return response;
        } catch (ResourceNotFoundException e) {
            return switch (e.getResourceName()) {
                case "game" -> new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
                default -> new ParticipantNotFoundError(e.getMessage(), (Long) e.getFieldValue());
            };
        }
    }

    private Object mapParticipantResourceNotFound(ResourceNotFoundException e) {
        return switch (e.getResourceName()) {
            case "game" -> new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
            case "player" -> new PlayerNotFoundError(e.getMessage(), (Long) e.getFieldValue(), null);
            default -> throw e;
        };
    }

    private Object mapUpdateParticipantResourceNotFound(ResourceNotFoundException e) {
        return switch (e.getResourceName()) {
            case "game" -> new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
            case "team-instance", "individual-participant" ->
                new ParticipantNotFoundError(e.getMessage(), (Long) e.getFieldValue());
            default -> throw e;
        };
    }

    private Map<Long, SportType> getSportTypes(Set<Long> gameIds, PlaygroundPrincipal principal) {
        Scrollable scrollable = new Scrollable(ScrollPosition.offset(), Limit.of(gameIds.size()), Sort.by("id"));
        Window<Game> games = gameService.getGames(gameIds, scrollable, principal);
        return games.getContent().stream().collect(Collectors.toMap(Game::getId, Game::getSportType));
    }

    private SportType getSportType(Long gameId, PlaygroundPrincipal principal) {
        return getSportTypes(Set.of(gameId), principal).get(gameId);
    }

    @BatchMapping(typeName = "IndividualParticipant", field = "player")
    public Map<IndividualParticipantGraphQLDto, PlayerGraphQLDto> player(
            List<IndividualParticipantGraphQLDto> individualParticipants,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<Long> playerIds = individualParticipants.stream()
                .map(IndividualParticipantGraphQLDto::getPlayerId)
                .collect(Collectors.toSet());
        ScrollPosition position = ScrollPosition.offset();
        Limit limit = GraphQLScrollUtil.defaultLimit();
        Sort sort = Sort.by("id").ascending();

        Map<Long, IndividualParticipantGraphQLDto> individualParticipantByPlayerId = individualParticipants.stream()
                .collect(Collectors.toMap(IndividualParticipantGraphQLDto::getPlayerId, Function.identity()));
        Map<IndividualParticipantGraphQLDto, PlayerGraphQLDto> response = new HashMap<>();

        boolean hasNext;
        do {
            Window<Player> window =
                    playerService.getPlayers(playerIds, new Scrollable(position, limit, sort), principal);
            for (Player player : window) {
                PlayerGraphQLDto playerGraphQLDto = conversionService.convert(player, PlayerGraphQLDto.class);
                response.put(individualParticipantByPlayerId.get(player.getId()), playerGraphQLDto);
            }

            hasNext = window.hasNext();
            if (hasNext) {
                position = window.positionAt(window.size() - 1);
            }
        } while (hasNext);

        if (principal != null) {
            response.replaceAll((key, player) -> {
                if (player != null
                        && player.getUserId() != null
                        && blockedUserContext.isBlocked(principal.id(), player.getUserId())) {
                    return player.withFieldsRedacted();
                }
                return player;
            });
        }
        return response;
    }

    @BatchMapping(typeName = "TeamInstance", field = "metadata")
    public Map<TeamInstanceGraphQLDto, Object> teamInstanceMetadata(List<TeamInstanceGraphQLDto> teamInstances) {
        Map<TeamInstanceGraphQLDto, Object> result = new HashMap<>();
        teamInstances.stream()
                .collect(Collectors.groupingBy(TeamInstanceGraphQLDto::getSportType))
                .forEach((sportType, instancesForSport) -> {
                    List<Long> ids = instancesForSport.stream()
                            .map(TeamInstanceGraphQLDto::getId)
                            .toList();
                    Scrollable scrollable =
                            new Scrollable(ScrollPosition.offset(), Limit.of(ids.size()), Sort.by("id"));
                    Map<Long, TeamParticipantMetadataEntity> metadataById =
                            participantMetadataService.getTeamMetadata(ids, sportType, scrollable).getContent().stream()
                                    .collect(Collectors.toMap(
                                            TeamParticipantMetadataEntity::getId, Function.identity()));
                    for (TeamInstanceGraphQLDto ti : instancesForSport) {
                        TeamParticipantMetadataEntity metadata = metadataById.get(ti.getId());
                        result.put(ti, metadata != null ? convertTeamMetadata(metadata) : null);
                    }
                });
        return result;
    }

    @BatchMapping(typeName = "IndividualParticipant", field = "metadata")
    public Map<IndividualParticipantGraphQLDto, Object> individualParticipantMetadata(
            List<IndividualParticipantGraphQLDto> individualParticipants) {
        Map<IndividualParticipantGraphQLDto, Object> result = new HashMap<>();
        individualParticipants.stream()
                .collect(Collectors.groupingBy(IndividualParticipantGraphQLDto::getSportType))
                .forEach((sportType, participantsForSport) -> {
                    List<Long> ids = participantsForSport.stream()
                            .map(IndividualParticipantGraphQLDto::getId)
                            .toList();
                    Scrollable scrollable =
                            new Scrollable(ScrollPosition.offset(), Limit.of(ids.size()), Sort.by("id"));
                    Map<Long, IndividualParticipantMetadataEntity> metadataById =
                            participantMetadataService
                                    .getIndividualMetadata(ids, sportType, scrollable)
                                    .getContent()
                                    .stream()
                                    .collect(Collectors.toMap(
                                            IndividualParticipantMetadataEntity::getId, Function.identity()));
                    for (IndividualParticipantGraphQLDto ip : participantsForSport) {
                        IndividualParticipantMetadataEntity metadata = metadataById.get(ip.getId());
                        result.put(ip, metadata != null ? convertIndividualMetadata(metadata) : null);
                    }
                });
        return result;
    }

    private Object convertTeamMetadata(TeamParticipantMetadataEntity metadata) {
        return switch (metadata) {
            case BasketballTeamMetadata m ->
                conversionService.convert(m, BasketballParticipantMetadataGraphQLDto.class);
            case TennisTeamMetadata m -> conversionService.convert(m, TennisParticipantMetadataGraphQLDto.class);
            case FootballTeamMetadata m -> conversionService.convert(m, FootballParticipantMetadataGraphQLDto.class);
        };
    }

    private Object convertIndividualMetadata(IndividualParticipantMetadataEntity metadata) {
        return switch (metadata) {
            case BasketballIndividualMetadata m ->
                conversionService.convert(m, BasketballParticipantMetadataGraphQLDto.class);
            case TennisIndividualMetadata m -> conversionService.convert(m, TennisParticipantMetadataGraphQLDto.class);
            case FootballIndividualMetadata m ->
                conversionService.convert(m, FootballParticipantMetadataGraphQLDto.class);
        };
    }

    @BatchMapping(typeName = "TeamInstance", field = "players")
    public Map<TeamInstanceGraphQLDto, List<PlayerGraphQLDto>> players(
            List<TeamInstanceGraphQLDto> teamInstances, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<Long> teamInstanceIds =
                teamInstances.stream().map(TeamInstanceGraphQLDto::getId).collect(Collectors.toSet());

        Map<Long, List<Player>> playersByTeamInstanceId =
                gameParticipantService.getPlayersInTeamInstances(teamInstanceIds, principal);

        // Map DTOs back to converted results
        Map<TeamInstanceGraphQLDto, List<PlayerGraphQLDto>> result = teamInstances.stream()
                .collect(Collectors.toMap(
                        teamInstance -> teamInstance,
                        teamInstance ->
                                playersByTeamInstanceId
                                        .getOrDefault(teamInstance.getId(), Collections.emptyList())
                                        .stream()
                                        .map(player -> conversionService.convert(player, PlayerGraphQLDto.class))
                                        .toList()));

        if (principal != null) {
            result.replaceAll((key, playerList) -> playerList.stream()
                    .map(player -> {
                        if (player.getUserId() != null
                                && blockedUserContext.isBlocked(principal.id(), player.getUserId())) {
                            return player.withFieldsRedacted();
                        }
                        return player;
                    })
                    .toList());
        }
        return result;
    }
}
