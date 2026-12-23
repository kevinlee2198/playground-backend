package com.wilton.playground.core.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.controller.dto.error.GameNotFoundError;
import com.wilton.playground.common.controller.dto.error.GameReadOnlyError;
import com.wilton.playground.common.controller.dto.error.InvalidInputError;
import com.wilton.playground.common.controller.dto.error.UserNotFoundError;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.GameReadOnlyException;
import com.wilton.playground.common.exception.InvalidInputException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.controller.dto.AddGameParticipantInputGraphQLDto;
import com.wilton.playground.core.controller.dto.AddGameParticipantResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.AddGameParticipantsInputGraphQLDto;
import com.wilton.playground.core.controller.dto.AddGameParticipantsResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.AddGuestToTeamInstanceInputGraphQLDto;
import com.wilton.playground.core.controller.dto.AddGuestToTeamInstanceResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.AddUserToTeamInstanceInputGraphQLDto;
import com.wilton.playground.core.controller.dto.AddUserToTeamInstanceResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.AddUsersToTeamInstanceInputGraphQLDto;
import com.wilton.playground.core.controller.dto.AddUsersToTeamInstanceResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.GameParticipantGraphQLDto;
import com.wilton.playground.core.controller.dto.GuestParticipantGraphQLDto;
import com.wilton.playground.core.controller.dto.IndividualParticipantGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveGameParticipantInputGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveGameParticipantResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveGameParticipantsInputGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveGameParticipantsResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveHiddenUserFromTeamInstanceInputGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveHiddenUserFromTeamInstanceResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveUserFromTeamInstanceInputGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveUserFromTeamInstanceResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveUsersFromTeamInstanceInputGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveUsersFromTeamInstanceResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.TeamInstanceGraphQLDto;
import com.wilton.playground.core.controller.dto.UpdateGameParticipantInputGraphQLDto;
import com.wilton.playground.core.controller.dto.UpdateGameParticipantResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.UpdateGameParticipantsInputGraphQLDto;
import com.wilton.playground.core.controller.dto.UpdateGameParticipantsResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.error.HiddenUserNotFoundError;
import com.wilton.playground.core.controller.dto.error.InvalidParticipantTypeError;
import com.wilton.playground.core.controller.dto.error.ParticipantNotFoundError;
import com.wilton.playground.core.controller.dto.error.PlayerLeftGameError;
import com.wilton.playground.core.controller.dto.error.PlayerNotAddableError;
import com.wilton.playground.core.controller.dto.error.TeamInstanceNotFoundError;
import com.wilton.playground.core.controller.dto.sport.baseball.BaseballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.basketball.BasketballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.football.FootballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.pickleball.PickleballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.tennis.TennisParticipantMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.volleyball.VolleyballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GuestParticipant;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.domain.sport.BaseballTeamMetadata;
import com.wilton.playground.core.domain.sport.BasketballIndividualMetadata;
import com.wilton.playground.core.domain.sport.BasketballTeamMetadata;
import com.wilton.playground.core.domain.sport.FootballTeamMetadata;
import com.wilton.playground.core.domain.sport.IndividualParticipantMetadataEntity;
import com.wilton.playground.core.domain.sport.PickleballIndividualMetadata;
import com.wilton.playground.core.domain.sport.PickleballTeamMetadata;
import com.wilton.playground.core.domain.sport.TeamParticipantMetadataEntity;
import com.wilton.playground.core.domain.sport.TennisIndividualMetadata;
import com.wilton.playground.core.domain.sport.TennisTeamMetadata;
import com.wilton.playground.core.domain.sport.VolleyballTeamMetadata;
import com.wilton.playground.core.exception.HiddenUserNotFoundException;
import com.wilton.playground.core.exception.PlayerLeftGameException;
import com.wilton.playground.core.exception.PlayerNotAddableException;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.ParticipantMetadataService;
import com.wilton.playground.core.service.UserRosterCommands;
import com.wilton.playground.core.service.dto.CreateIndividualParticipantRequest;
import com.wilton.playground.core.service.dto.CreateTeamInstanceRequest;
import com.wilton.playground.core.service.dto.UpdateIndividualParticipantRequest;
import com.wilton.playground.core.service.dto.UpdateTeamInstanceRequest;
import com.wilton.playground.user.controller.dto.HiddenUsers;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.PlaygroundUserService;
import jakarta.validation.Valid;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
class GameParticipantController {
    private static final Logger log = LoggerFactory.getLogger(GameParticipantController.class);

    private final GameParticipantService gameParticipantService;
    private final UserRosterCommands userRosterCommands;
    private final GameService gameService;
    private final ParticipantMetadataService participantMetadataService;
    private final ConversionService conversionService;
    private final PlaygroundUserService playgroundUserService;
    private final HiddenUsers hiddenUsers;

    @Autowired
    GameParticipantController(
            GameParticipantService gameParticipantService,
            UserRosterCommands userRosterCommands,
            GameService gameService,
            ParticipantMetadataService participantMetadataService,
            ConversionService conversionService,
            PlaygroundUserService playgroundUserService,
            HiddenUsers hiddenUsers) {
        this.gameParticipantService = gameParticipantService;
        this.userRosterCommands = userRosterCommands;
        this.gameService = gameService;
        this.participantMetadataService = participantMetadataService;
        this.conversionService = conversionService;
        this.playgroundUserService = playgroundUserService;
        this.hiddenUsers = hiddenUsers;
    }

    @SchemaMapping(typeName = "Game", field = "participants")
    public Window<GameParticipantGraphQLDto> participants(
            GameGraphQLDto game, ScrollSubrange subrange, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Sort sort = Sort.by("id").ascending();

        Scrollable scrollable = new Scrollable(position, limit, sort);

        if (ParticipationType.TEAM == game.getParticipationType()) {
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
            @Argument @Valid AddGameParticipantInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            GameParticipantGraphQLDto participant;
            if (input.individual() != null) {
                CreateIndividualParticipantRequest request =
                        conversionService.convert(input.individual(), CreateIndividualParticipantRequest.class);
                IndividualParticipant individualParticipant =
                        userRosterCommands.addIndividualParticipant(request, principal);
                IndividualParticipantGraphQLDto dto =
                        conversionService.convert(individualParticipant, IndividualParticipantGraphQLDto.class);
                dto.setSportType(getSportType(input.individual().gameId(), principal));
                participant = dto;
            } else {
                CreateTeamInstanceRequest request =
                        conversionService.convert(input.teamInstance(), CreateTeamInstanceRequest.class);
                TeamInstance teamInstance = userRosterCommands.createTeamInstance(request, principal);
                TeamInstanceGraphQLDto dto = conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class);
                dto.setSportType(getSportType(input.teamInstance().gameId(), principal));
                participant = dto;
            }
            return new AddGameParticipantResponseGraphQLDto(participant);
        } catch (ResourceNotFoundException e) {
            return mapParticipantResourceNotFound(e);
        } catch (GameReadOnlyException e) {
            return new GameReadOnlyError(e.getMessage(), e.getGameId());
        } catch (PlayerNotAddableException e) {
            return new PlayerNotAddableError(e.getMessage(), e.getUserIds());
        } catch (PlayerLeftGameException e) {
            return new PlayerLeftGameError(e.getMessage(), e.getUserIds());
        } catch (InvalidInputException e) {
            return InvalidInputError.from(e);
        } catch (IllegalArgumentException e) {
            return new InvalidParticipantTypeError(e.getMessage());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object addGameParticipants(
            @Argument @Valid AddGameParticipantsInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            List<GameParticipantGraphQLDto> participants = new ArrayList<>();

            if (input.teamInstances() != null) {
                Long gameId = input.teamInstances().gameId();
                SportType sportType = getSportType(gameId, principal);
                List<CreateTeamInstanceRequest> requests = input.teamInstances().teamInstances().stream()
                        .map(dto -> {
                            CreateTeamInstanceRequest req =
                                    conversionService.convert(dto, CreateTeamInstanceRequest.class);
                            req.setGameId(gameId);
                            return req;
                        })
                        .toList();
                List<TeamInstance> teamInstances = userRosterCommands.createTeamInstances(requests, principal);
                for (TeamInstance savedTeamInstance : teamInstances) {
                    TeamInstanceGraphQLDto dto =
                            conversionService.convert(savedTeamInstance, TeamInstanceGraphQLDto.class);
                    dto.setSportType(sportType);
                    participants.add(dto);
                }
            } else {
                Long gameId = input.individuals().gameId();
                SportType sportType = getSportType(gameId, principal);
                for (IndividualParticipant individualParticipant : userRosterCommands.addIndividualParticipants(
                        gameId, input.individuals().userIds(), principal)) {
                    IndividualParticipantGraphQLDto dto =
                            conversionService.convert(individualParticipant, IndividualParticipantGraphQLDto.class);
                    dto.setSportType(sportType);
                    participants.add(dto);
                }
            }
            return new AddGameParticipantsResponseGraphQLDto(participants);
        } catch (ResourceNotFoundException e) {
            return mapParticipantResourceNotFound(e);
        } catch (GameReadOnlyException e) {
            return new GameReadOnlyError(e.getMessage(), e.getGameId());
        } catch (PlayerNotAddableException e) {
            return new PlayerNotAddableError(e.getMessage(), e.getUserIds());
        } catch (PlayerLeftGameException e) {
            return new PlayerLeftGameError(e.getMessage(), e.getUserIds());
        } catch (InvalidInputException e) {
            return InvalidInputError.from(e);
        } catch (IllegalArgumentException e) {
            return new InvalidParticipantTypeError(e.getMessage());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object updateGameParticipant(
            @Argument @Valid UpdateGameParticipantInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            GameParticipantGraphQLDto participant = null;

            if (input.teamInstance() != null) {
                UpdateTeamInstanceRequest request =
                        conversionService.convert(input.teamInstance(), UpdateTeamInstanceRequest.class);
                TeamInstance teamInstance = userRosterCommands.updateTeamInstance(request, principal);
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
            return new UpdateGameParticipantResponseGraphQLDto(participant);
        } catch (ResourceNotFoundException e) {
            return mapUpdateParticipantResourceNotFound(e);
        } catch (GameReadOnlyException e) {
            return new GameReadOnlyError(e.getMessage(), e.getGameId());
        } catch (PlayerNotAddableException e) {
            return new PlayerNotAddableError(e.getMessage(), e.getUserIds());
        } catch (PlayerLeftGameException e) {
            return new PlayerLeftGameError(e.getMessage(), e.getUserIds());
        } catch (InvalidInputException e) {
            if ("NULL_NOT_ALLOWED".equals(e.getCode())) {
                throw e;
            }
            return InvalidInputError.from(e);
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object updateGameParticipants(
            @Argument @Valid UpdateGameParticipantsInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        try {
            List<GameParticipantGraphQLDto> participants = new ArrayList<>();

            if (input.teamInstances() != null) {
                List<UpdateTeamInstanceRequest> requests = input.teamInstances().teamInstances().stream()
                        .map(dto -> conversionService.convert(dto, UpdateTeamInstanceRequest.class))
                        .toList();
                List<TeamInstance> savedTeamInstances = userRosterCommands.updateTeamInstances(requests, principal);
                Set<Long> gameIds = savedTeamInstances.stream()
                        .map(ti -> ti.getGame().getId())
                        .collect(Collectors.toSet());
                Map<Long, SportType> sportTypes = getSportTypes(gameIds, principal, blockedUserContext);
                for (TeamInstance savedTeamInstance : savedTeamInstances) {
                    TeamInstanceGraphQLDto dto =
                            conversionService.convert(savedTeamInstance, TeamInstanceGraphQLDto.class);
                    dto.setSportType(sportTypes.get(savedTeamInstance.getGame().getId()));
                    participants.add(dto);
                }
            } else if (input.individuals() != null) {
                List<UpdateIndividualParticipantRequest> requests = input.individuals().individuals().stream()
                        .map(dto -> conversionService.convert(dto, UpdateIndividualParticipantRequest.class))
                        .toList();
                List<IndividualParticipant> savedParticipants =
                        gameParticipantService.updateIndividualParticipants(requests, principal);
                Set<Long> gameIds = savedParticipants.stream()
                        .map(ip -> ip.getGame().getId())
                        .collect(Collectors.toSet());
                Map<Long, SportType> sportTypes = getSportTypes(gameIds, principal, blockedUserContext);
                for (IndividualParticipant savedParticipant : savedParticipants) {
                    IndividualParticipantGraphQLDto dto =
                            conversionService.convert(savedParticipant, IndividualParticipantGraphQLDto.class);
                    dto.setSportType(sportTypes.get(savedParticipant.getGame().getId()));
                    participants.add(dto);
                }
            }
            return new UpdateGameParticipantsResponseGraphQLDto(participants);
        } catch (ResourceNotFoundException e) {
            return mapUpdateParticipantResourceNotFound(e);
        } catch (GameReadOnlyException e) {
            return new GameReadOnlyError(e.getMessage(), e.getGameId());
        } catch (PlayerNotAddableException e) {
            return new PlayerNotAddableError(e.getMessage(), e.getUserIds());
        } catch (PlayerLeftGameException e) {
            return new PlayerLeftGameError(e.getMessage(), e.getUserIds());
        } catch (InvalidInputException e) {
            if ("NULL_NOT_ALLOWED".equals(e.getCode())) {
                throw e;
            }
            return InvalidInputError.from(e);
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object addUserToTeamInstance(
            @Argument AddUserToTeamInstanceInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            TeamInstance teamInstance =
                    userRosterCommands.addUserToTeamInstance(input.teamInstanceId(), input.userId(), principal);
            TeamInstanceGraphQLDto dto = conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class);
            dto.setSportType(getSportType(teamInstance.getGame().getId(), principal));
            return new AddUserToTeamInstanceResponseGraphQLDto(dto);
        } catch (ResourceNotFoundException e) {
            return mapTeamOrUserNotFound(e);
        } catch (GameReadOnlyException e) {
            return new GameReadOnlyError(e.getMessage(), e.getGameId());
        } catch (PlayerNotAddableException e) {
            return new PlayerNotAddableError(e.getMessage(), e.getUserIds());
        } catch (PlayerLeftGameException e) {
            return new PlayerLeftGameError(e.getMessage(), e.getUserIds());
        } catch (InvalidInputException e) {
            return InvalidInputError.from(e);
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object addUsersToTeamInstance(
            @Argument @Valid AddUsersToTeamInstanceInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            TeamInstance teamInstance =
                    userRosterCommands.addUsersToTeamInstance(input.teamInstanceId(), input.userIds(), principal);
            TeamInstanceGraphQLDto dto = conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class);
            dto.setSportType(getSportType(teamInstance.getGame().getId(), principal));
            return new AddUsersToTeamInstanceResponseGraphQLDto(dto);
        } catch (ResourceNotFoundException e) {
            return mapTeamOrUserNotFound(e);
        } catch (GameReadOnlyException e) {
            return new GameReadOnlyError(e.getMessage(), e.getGameId());
        } catch (PlayerNotAddableException e) {
            return new PlayerNotAddableError(e.getMessage(), e.getUserIds());
        } catch (PlayerLeftGameException e) {
            return new PlayerLeftGameError(e.getMessage(), e.getUserIds());
        } catch (InvalidInputException e) {
            return InvalidInputError.from(e);
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object addGuestToTeamInstance(
            @Argument @Valid AddGuestToTeamInstanceInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            TeamInstance teamInstance = gameParticipantService.addGuestToTeamInstance(
                    input.teamInstanceId(), input.displayName(), principal);
            TeamInstanceGraphQLDto dto = conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class);
            dto.setSportType(getSportType(teamInstance.getGame().getId(), principal));
            return new AddGuestToTeamInstanceResponseGraphQLDto(dto);
        } catch (ResourceNotFoundException e) {
            return mapTeamOrUserNotFound(e);
        } catch (GameReadOnlyException e) {
            return new GameReadOnlyError(e.getMessage(), e.getGameId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object removeUserFromTeamInstance(
            @Argument RemoveUserFromTeamInstanceInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            TeamInstance teamInstance = gameParticipantService.removeUserFromTeamInstance(
                    input.teamInstanceId(), input.userId(), principal);
            TeamInstanceGraphQLDto dto = conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class);
            dto.setSportType(getSportType(teamInstance.getGame().getId(), principal));
            return new RemoveUserFromTeamInstanceResponseGraphQLDto(dto);
        } catch (ResourceNotFoundException e) {
            return mapTeamOrUserNotFound(e);
        } catch (GameReadOnlyException e) {
            return new GameReadOnlyError(e.getMessage(), e.getGameId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object removeHiddenUserFromTeamInstance(
            @Argument RemoveHiddenUserFromTeamInstanceInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            TeamInstance teamInstance = gameParticipantService.removeHiddenUserFromTeamInstance(
                    input.teamInstanceId(), input.hiddenUserId(), principal);
            TeamInstanceGraphQLDto dto = conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class);
            dto.setSportType(getSportType(teamInstance.getGame().getId(), principal));
            return new RemoveHiddenUserFromTeamInstanceResponseGraphQLDto(dto);
        } catch (ResourceNotFoundException e) {
            return mapTeamOrUserNotFound(e);
        } catch (HiddenUserNotFoundException e) {
            return new HiddenUserNotFoundError(e.getMessage());
        } catch (GameReadOnlyException e) {
            return new GameReadOnlyError(e.getMessage(), e.getGameId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object removeUsersFromTeamInstance(
            @Argument @Valid RemoveUsersFromTeamInstanceInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            TeamInstance teamInstance = gameParticipantService.removeUsersFromTeamInstance(
                    input.teamInstanceId(), input.userIds(), principal);
            TeamInstanceGraphQLDto dto = conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class);
            dto.setSportType(getSportType(teamInstance.getGame().getId(), principal));
            return new RemoveUsersFromTeamInstanceResponseGraphQLDto(dto);
        } catch (ResourceNotFoundException e) {
            return mapTeamOrUserNotFound(e);
        } catch (GameReadOnlyException e) {
            return new GameReadOnlyError(e.getMessage(), e.getGameId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object removeGameParticipant(
            @Argument RemoveGameParticipantInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            if (input.individual() != null) {
                Long id = input.individual().id();
                gameParticipantService
                        .deleteIndividualParticipant(id, principal)
                        .orElseThrow(() -> new ResourceNotFoundException("individual-participant", "id", id));
                return new RemoveGameParticipantResponseGraphQLDto(id);
            }
            Long id = input.teamInstance().id();
            gameParticipantService
                    .deleteTeamInstance(id, principal)
                    .orElseThrow(() -> new ResourceNotFoundException("team-instance", "id", id));
            return new RemoveGameParticipantResponseGraphQLDto(id);
        } catch (ResourceNotFoundException e) {
            return mapRemoveParticipantResourceNotFound(e);
        } catch (GameReadOnlyException e) {
            return new GameReadOnlyError(e.getMessage(), e.getGameId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object removeGameParticipants(
            @Argument RemoveGameParticipantsInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            List<Long> ids;

            if (input.individuals() != null) {
                List<IndividualParticipant> deleted = gameParticipantService.deleteIndividualParticipants(
                        input.individuals().ids(), principal);
                ids = deleted.stream().map(IndividualParticipant::getId).toList();
            } else {
                List<TeamInstance> deleted = gameParticipantService.deleteTeamInstances(
                        input.teamInstances().ids(), principal);
                ids = deleted.stream().map(TeamInstance::getId).toList();
            }
            return new RemoveGameParticipantsResponseGraphQLDto(ids);
        } catch (ResourceNotFoundException e) {
            return mapRemoveParticipantResourceNotFound(e);
        } catch (GameReadOnlyException e) {
            return new GameReadOnlyError(e.getMessage(), e.getGameId());
        }
    }

    private Object mapParticipantResourceNotFound(ResourceNotFoundException e) {
        return switch (e.getResourceName()) {
            case "game" -> new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
            case "user" -> new UserNotFoundError(e.getMessage(), (Long) e.getFieldValue());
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

    private Object mapRemoveParticipantResourceNotFound(ResourceNotFoundException e) {
        return switch (e.getResourceName()) {
            case "game" -> new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
            default -> new ParticipantNotFoundError(e.getMessage(), (Long) e.getFieldValue());
        };
    }

    private Object mapTeamOrUserNotFound(ResourceNotFoundException e) {
        return switch (e.getResourceName()) {
            case "team-instance" -> new TeamInstanceNotFoundError(e.getMessage(), (Long) e.getFieldValue());
            case "user" -> new UserNotFoundError(e.getMessage(), (Long) e.getFieldValue());
            default -> throw e;
        };
    }

    private Map<Long, SportType> getSportTypes(
            Set<Long> gameIds, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext) {
        Scrollable scrollable = Scrollable.ofSize(gameIds.size());
        Window<Game> games = gameService.getGames(gameIds, scrollable, principal, blockedUserContext);
        return games.getContent().stream().collect(Collectors.toMap(Game::getId, Game::getSportType));
    }

    private SportType getSportType(Long gameId, PlaygroundPrincipal principal) {
        return getSportTypes(Set.of(gameId), principal, null).get(gameId);
    }

    @BatchMapping(typeName = "IndividualParticipant", field = "participant")
    public Map<IndividualParticipantGraphQLDto, Object> participant(
            List<IndividualParticipantGraphQLDto> individualParticipants,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        Map<Long, List<IndividualParticipantGraphQLDto>> participantsByUserId = new HashMap<>();
        Map<Long, List<IndividualParticipantGraphQLDto>> participantsByGuestId = new HashMap<>();
        for (IndividualParticipantGraphQLDto ip : individualParticipants) {
            if (ip.getUserId() != null) {
                participantsByUserId
                        .computeIfAbsent(ip.getUserId(), id -> new ArrayList<>())
                        .add(ip);
            } else if (ip.getGuestParticipantId() != null) {
                participantsByGuestId
                        .computeIfAbsent(ip.getGuestParticipantId(), id -> new ArrayList<>())
                        .add(ip);
            }
        }

        Map<IndividualParticipantGraphQLDto, Object> response = new HashMap<>();
        if (!participantsByGuestId.isEmpty()) {
            for (GuestParticipant guest : gameParticipantService.getGuestParticipants(participantsByGuestId.keySet())) {
                GuestParticipantGraphQLDto guestDto =
                        conversionService.convert(guest, GuestParticipantGraphQLDto.class);
                for (IndividualParticipantGraphQLDto ip : participantsByGuestId.get(guest.getId())) {
                    response.put(ip, guestDto);
                }
            }
        }
        if (participantsByUserId.isEmpty()) {
            return response;
        }

        Scrollable scrollable = Scrollable.unbounded();
        boolean hasNext;
        do {
            Window<PlaygroundUser> window =
                    playgroundUserService.getUsers(participantsByUserId.keySet(), scrollable, principal);
            for (PlaygroundUser user : window) {
                List<IndividualParticipantGraphQLDto> ips = participantsByUserId.get(user.getId());
                if (ips != null) {
                    UserGraphQLDto userDto = conversionService.convert(user, UserGraphQLDto.class);
                    for (IndividualParticipantGraphQLDto ip : ips) {
                        response.put(ip, hiddenUsers.onGame(userDto, ip.getGameId(), principal, blockedUserContext));
                    }
                }
            }

            hasNext = window.hasNext();
            if (hasNext) {
                scrollable = scrollable.withPosition(window.positionAt(window.size() - 1));
            }
        } while (hasNext);

        return response;
    }

    @BatchMapping(typeName = "Game", field = "selfRemovedUsers")
    public Map<GameGraphQLDto, List<UserGraphQLDto>> selfRemovedUsers(
            List<GameGraphQLDto> games,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        Map<GameGraphQLDto, List<UserGraphQLDto>> result = new HashMap<>();
        Set<Long> recordedGameIds = new HashSet<>();
        for (GameGraphQLDto game : games) {
            result.put(game, List.of());
            if (game.getRecording() != null) {
                recordedGameIds.add(game.getId());
            }
        }
        if (recordedGameIds.isEmpty()) {
            return result;
        }
        Map<Long, List<Long>> userIdsByGameId =
                gameParticipantService.getSelfRemovedUserIds(recordedGameIds, principal);
        if (userIdsByGameId.isEmpty()) {
            return result;
        }

        Set<Long> userIds = new HashSet<>();
        userIdsByGameId.values().forEach(userIds::addAll);
        Map<Long, UserGraphQLDto> usersById = loadUsersById(HiddenUsers.shown(userIds, blockedUserContext), principal);

        for (GameGraphQLDto game : games) {
            List<Long> gameUserIds = userIdsByGameId.get(game.getId());
            if (gameUserIds != null) {
                result.put(
                        game,
                        gameUserIds.stream()
                                .map(usersById::get)
                                .filter(Objects::nonNull)
                                .toList());
            }
        }
        return result;
    }

    @BatchMapping(typeName = "TeamInstance", field = "guests")
    public Map<TeamInstanceGraphQLDto, List<GuestParticipantGraphQLDto>> teamInstanceGuests(
            List<TeamInstanceGraphQLDto> teamInstances) {
        Set<Long> teamInstanceIds =
                teamInstances.stream().map(TeamInstanceGraphQLDto::getId).collect(Collectors.toSet());
        Map<Long, List<GuestParticipant>> guestsByTeamInstanceId =
                gameParticipantService.getGuestsInTeamInstances(teamInstanceIds);

        Map<TeamInstanceGraphQLDto, List<GuestParticipantGraphQLDto>> result = new HashMap<>();
        for (TeamInstanceGraphQLDto teamInstance : teamInstances) {
            result.put(
                    teamInstance,
                    guestsByTeamInstanceId.getOrDefault(teamInstance.getId(), List.of()).stream()
                            .map(guest -> conversionService.convert(guest, GuestParticipantGraphQLDto.class))
                            .toList());
        }
        return result;
    }

    @BatchMapping(typeName = "GuestParticipant", field = "addedBy")
    public Map<GuestParticipantGraphQLDto, UserGraphQLDto> guestAddedBy(
            List<GuestParticipantGraphQLDto> guests,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        Set<Long> userIds = HiddenUsers.shown(
                guests.stream().map(GuestParticipantGraphQLDto::addedByUserId).toList(), blockedUserContext);
        Map<Long, UserGraphQLDto> usersById = loadUsersById(userIds, principal);

        Map<GuestParticipantGraphQLDto, UserGraphQLDto> result = new HashMap<>();
        for (GuestParticipantGraphQLDto guest : guests) {
            result.put(guest, usersById.get(guest.addedByUserId()));
        }
        return result;
    }

    private Map<Long, UserGraphQLDto> loadUsersById(Set<Long> userIds, PlaygroundPrincipal principal) {
        Map<Long, UserGraphQLDto> usersById = new HashMap<>();
        if (userIds.isEmpty()) {
            return usersById;
        }
        for (PlaygroundUser user :
                playgroundUserService.getUsers(userIds, Scrollable.ofSize(userIds.size()), principal)) {
            usersById.put(user.getId(), conversionService.convert(user, UserGraphQLDto.class));
        }
        return usersById;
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
                    Scrollable scrollable = Scrollable.ofSize(ids.size());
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
                    Scrollable scrollable = Scrollable.ofSize(ids.size());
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
            case BaseballTeamMetadata m -> conversionService.convert(m, BaseballParticipantMetadataGraphQLDto.class);
            case BasketballTeamMetadata m ->
                conversionService.convert(m, BasketballParticipantMetadataGraphQLDto.class);
            case TennisTeamMetadata m -> conversionService.convert(m, TennisParticipantMetadataGraphQLDto.class);
            case FootballTeamMetadata m -> conversionService.convert(m, FootballParticipantMetadataGraphQLDto.class);
            case PickleballTeamMetadata m ->
                conversionService.convert(m, PickleballParticipantMetadataGraphQLDto.class);
            case VolleyballTeamMetadata m ->
                conversionService.convert(m, VolleyballParticipantMetadataGraphQLDto.class);
        };
    }

    private Object convertIndividualMetadata(IndividualParticipantMetadataEntity metadata) {
        return switch (metadata) {
            case BasketballIndividualMetadata m ->
                conversionService.convert(m, BasketballParticipantMetadataGraphQLDto.class);
            case TennisIndividualMetadata m -> conversionService.convert(m, TennisParticipantMetadataGraphQLDto.class);
            case PickleballIndividualMetadata m ->
                conversionService.convert(m, PickleballParticipantMetadataGraphQLDto.class);
        };
    }

    @BatchMapping(typeName = "TeamInstance", field = "roster")
    public Map<TeamInstanceGraphQLDto, List<Object>> roster(
            List<TeamInstanceGraphQLDto> teamInstances,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        Set<Long> teamInstanceIds =
                teamInstances.stream().map(TeamInstanceGraphQLDto::getId).collect(Collectors.toSet());

        Map<Long, List<PlaygroundUser>> rosterByTeamInstanceId =
                gameParticipantService.getRosterInTeamInstances(teamInstanceIds, principal);

        Map<TeamInstanceGraphQLDto, List<Object>> result = new HashMap<>();
        for (TeamInstanceGraphQLDto teamInstance : teamInstances) {
            List<PlaygroundUser> users =
                    rosterByTeamInstanceId.getOrDefault(teamInstance.getId(), Collections.emptyList());
            List<UserGraphQLDto> userDtos = users.stream()
                    .map(user -> conversionService.convert(user, UserGraphQLDto.class))
                    .toList();
            result.put(
                    teamInstance,
                    hiddenUsers.playersOnGame(userDtos, teamInstance.getGameId(), principal, blockedUserContext));
        }
        return result;
    }
}
