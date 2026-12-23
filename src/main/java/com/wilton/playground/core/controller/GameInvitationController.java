package com.wilton.playground.core.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.controller.dto.error.GameNotFoundError;
import com.wilton.playground.common.controller.dto.error.GameReadOnlyError;
import com.wilton.playground.common.controller.dto.error.UserBlockedError;
import com.wilton.playground.common.controller.dto.error.UserNotFoundError;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.GameReadOnlyException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.dto.AcceptGameInvitationInputGraphQLDto;
import com.wilton.playground.core.controller.dto.AcceptGameInvitationResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.CancelGameInvitationInputGraphQLDto;
import com.wilton.playground.core.controller.dto.CancelGameInvitationResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.DeclineGameInvitationInputGraphQLDto;
import com.wilton.playground.core.controller.dto.DeclineGameInvitationResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.GameInvitationGraphQLDto;
import com.wilton.playground.core.controller.dto.SendGameInvitationInputGraphQLDto;
import com.wilton.playground.core.controller.dto.SendGameInvitationItemResultGraphQLDto;
import com.wilton.playground.core.controller.dto.SendGameInvitationResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.SendGameInvitationsInputGraphQLDto;
import com.wilton.playground.core.controller.dto.SendGameInvitationsResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.error.AlreadyInvitedError;
import com.wilton.playground.core.controller.dto.error.AlreadyParticipantError;
import com.wilton.playground.core.controller.dto.error.GameCompleteError;
import com.wilton.playground.core.controller.dto.error.InvalidInvitationStatusError;
import com.wilton.playground.core.controller.dto.error.InvitationNotFoundError;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.GameInvitation;
import com.wilton.playground.core.domain.GameInvitationStatus;
import com.wilton.playground.core.exception.AlreadyInvitedException;
import com.wilton.playground.core.exception.AlreadyParticipantException;
import com.wilton.playground.core.exception.GameCompleteException;
import com.wilton.playground.core.exception.InvalidInvitationStatusException;
import com.wilton.playground.core.service.GameInvitationService;
import com.wilton.playground.core.service.GameMemberService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.dto.SendGameInvitationsServiceResult;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.exception.UserBlockedException;
import com.wilton.playground.user.service.PlaygroundUserService;
import jakarta.validation.Valid;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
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
class GameInvitationController {

    private static final Logger log = LoggerFactory.getLogger(GameInvitationController.class);

    private final GameInvitationService gameInvitationService;
    private final GameMemberService gameMemberService;
    private final GameService gameService;
    private final ConversionService conversionService;
    private final PlaygroundUserService playgroundUserService;
    private final GameGraphQLDtoFactory gameGraphQLDtoFactory;

    @Autowired
    GameInvitationController(
            GameInvitationService gameInvitationService,
            GameMemberService gameMemberService,
            GameService gameService,
            ConversionService conversionService,
            PlaygroundUserService playgroundUserService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory) {
        this.gameInvitationService = gameInvitationService;
        this.gameMemberService = gameMemberService;
        this.gameService = gameService;
        this.conversionService = conversionService;
        this.playgroundUserService = playgroundUserService;
        this.gameGraphQLDtoFactory = gameGraphQLDtoFactory;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object sendGameInvitation(
            @Argument SendGameInvitationInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            GameInvitation invitation = gameInvitationService.sendInvitation(input.gameId(), input.userId(), principal);
            GameInvitationGraphQLDto dto = invitation != null ? toDto(invitation) : null;
            return new SendGameInvitationResponseGraphQLDto(dto);
        } catch (ResourceNotFoundException e) {
            if ("game".equals(e.getResourceName())) {
                return new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
            }
            return new UserNotFoundError(e.getMessage(), (Long) e.getFieldValue());
        } catch (GameReadOnlyException e) {
            return new GameReadOnlyError(e.getMessage(), e.getGameId());
        } catch (AlreadyInvitedException e) {
            return new AlreadyInvitedError(e.getMessage());
        } catch (AlreadyParticipantException e) {
            return new AlreadyParticipantError(e.getMessage());
        } catch (UserBlockedException e) {
            return new UserBlockedError(e.getMessage());
        } catch (GameCompleteException e) {
            return new GameCompleteError(e.getMessage());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object sendGameInvitations(
            @Argument @Valid SendGameInvitationsInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            SendGameInvitationsServiceResult serviceResult =
                    gameInvitationService.sendInvitations(input.gameId(), input.userIds(), principal);

            List<SendGameInvitationItemResultGraphQLDto> itemResults = new ArrayList<>();
            for (var item : serviceResult.results()) {
                GameInvitationGraphQLDto invitationDto = item.invitation() != null ? toDto(item.invitation()) : null;
                Object error = mapItemError(item.error());
                itemResults.add(new SendGameInvitationItemResultGraphQLDto(item.userId(), invitationDto, error));
            }
            return new SendGameInvitationsResponseGraphQLDto(itemResults);
        } catch (ResourceNotFoundException e) {
            if ("game".equals(e.getResourceName())) {
                return new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
            }
            return new GameNotFoundError(e.getMessage(), null);
        } catch (GameReadOnlyException e) {
            return new GameReadOnlyError(e.getMessage(), e.getGameId());
        } catch (GameCompleteException e) {
            return new GameCompleteError(e.getMessage());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object acceptGameInvitation(
            @Argument AcceptGameInvitationInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            GameInvitation invitation = gameInvitationService.acceptInvitation(input.invitationId(), principal);
            return new AcceptGameInvitationResponseGraphQLDto(toDto(invitation));
        } catch (ResourceNotFoundException e) {
            return new InvitationNotFoundError(e.getMessage());
        } catch (InvalidInvitationStatusException e) {
            return new InvalidInvitationStatusError(e.getMessage());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object declineGameInvitation(
            @Argument DeclineGameInvitationInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            gameInvitationService.declineInvitation(input.invitationId(), principal);
            return new DeclineGameInvitationResponseGraphQLDto(input.invitationId());
        } catch (ResourceNotFoundException e) {
            return new InvitationNotFoundError(e.getMessage());
        } catch (InvalidInvitationStatusException e) {
            return new InvalidInvitationStatusError(e.getMessage());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object cancelGameInvitation(
            @Argument CancelGameInvitationInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            GameInvitation invitation = gameInvitationService.cancelInvitation(input.invitationId(), principal);
            return new CancelGameInvitationResponseGraphQLDto(toDto(invitation));
        } catch (ResourceNotFoundException e) {
            return new InvitationNotFoundError(e.getMessage());
        } catch (InvalidInvitationStatusException e) {
            return new InvalidInvitationStatusError(e.getMessage());
        }
    }

    @SchemaMapping(typeName = "Game", field = "invitations")
    public Window<GameInvitationGraphQLDto> invitations(
            GameGraphQLDto game,
            @Argument GameInvitationStatus status,
            ScrollSubrange subrange,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        if (principal == null || gameMemberService.getViewerRole(game.getId(), principal.id()) == null) {
            return Window.from(List.of(), ignored -> ScrollPosition.keyset(), false);
        }

        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Sort sort = Sort.by("createdDate").descending().and(Sort.by("id").descending());

        Window<GameInvitation> invitations =
                gameInvitationService.getGameInvitations(game.getId(), status, new Scrollable(position, limit, sort));
        return invitations.map(this::toDto);
    }

    @BatchMapping(typeName = "Game", field = "viewerInvitation")
    public Map<GameGraphQLDto, GameInvitationGraphQLDto> viewerInvitation(
            List<GameGraphQLDto> games, @ContextValue(required = false) PlaygroundPrincipal principal) {
        // Use HashMap -- Collectors.toMap throws NPE on null values
        Map<GameGraphQLDto, GameInvitationGraphQLDto> result = new HashMap<>();
        if (principal == null) {
            for (GameGraphQLDto game : games) {
                result.put(game, null);
            }
            return result;
        }

        Set<Long> gameIds = games.stream().map(GameGraphQLDto::getId).collect(Collectors.toSet());
        Map<Long, GameInvitation> invitationsByGame =
                gameInvitationService.getViewerInvitationsByGameIds(gameIds, principal.id());

        for (GameGraphQLDto game : games) {
            GameInvitation invitation = invitationsByGame.get(game.getId());
            result.put(game, invitation != null ? toDto(invitation) : null);
        }
        return result;
    }

    @BatchMapping(typeName = "GameInvitation", field = "inviter")
    public Map<GameInvitationGraphQLDto, UserGraphQLDto> inviter(
            List<GameInvitationGraphQLDto> invitations, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return resolveUsers(
                invitations,
                invitations.stream().map(GameInvitationGraphQLDto::inviterId).toList(),
                principal);
    }

    @BatchMapping(typeName = "GameInvitation", field = "invitee")
    public Map<GameInvitationGraphQLDto, UserGraphQLDto> invitee(
            List<GameInvitationGraphQLDto> invitations, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return resolveUsers(
                invitations,
                invitations.stream().map(GameInvitationGraphQLDto::inviteeId).toList(),
                principal);
    }

    @BatchMapping(typeName = "GameInvitation", field = "game")
    public Map<GameInvitationGraphQLDto, GameGraphQLDto> game(
            List<GameInvitationGraphQLDto> invitations,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        Set<Long> gameIds = invitations.stream()
                .map(GameInvitationGraphQLDto::gameId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, GameGraphQLDto> gameCache = gameGraphQLDtoFactory.createMap(gameService
                .getGames(gameIds, Scrollable.ofSize(gameIds.size()), principal, blockedUserContext)
                .getContent());

        Map<GameInvitationGraphQLDto, GameGraphQLDto> result = new HashMap<>();
        for (GameInvitationGraphQLDto inv : invitations) {
            result.put(inv, gameCache.get(inv.gameId()));
        }
        return result;
    }

    private Map<GameInvitationGraphQLDto, UserGraphQLDto> resolveUsers(
            List<GameInvitationGraphQLDto> invitations, List<Long> userIds, PlaygroundPrincipal principal) {
        Set<Long> uniqueUserIds = userIds.stream().filter(Objects::nonNull).collect(Collectors.toSet());

        Map<Long, UserGraphQLDto> userCache = new HashMap<>();
        if (!uniqueUserIds.isEmpty()) {
            var scrollable = Scrollable.ofSize(uniqueUserIds.size());
            Window<PlaygroundUser> users = playgroundUserService.getUsers(uniqueUserIds, scrollable, principal);
            for (PlaygroundUser user : users) {
                userCache.put(user.getId(), conversionService.convert(user, UserGraphQLDto.class));
            }
        }

        Map<GameInvitationGraphQLDto, UserGraphQLDto> result = new HashMap<>();
        for (int i = 0; i < invitations.size(); i++) {
            result.put(invitations.get(i), userCache.get(userIds.get(i)));
        }
        return result;
    }

    private GameInvitationGraphQLDto toDto(GameInvitation invitation) {
        return conversionService.convert(invitation, GameInvitationGraphQLDto.class);
    }

    private Object mapItemError(Exception error) {
        return switch (error) {
            case null -> null;
            case ResourceNotFoundException e ->
                "user".equals(e.getResourceName())
                        ? new UserNotFoundError(e.getMessage(), (Long) e.getFieldValue())
                        : new GameNotFoundError(e.getMessage(), null);
            case AlreadyInvitedException e -> new AlreadyInvitedError(e.getMessage());
            case AlreadyParticipantException e -> new AlreadyParticipantError(e.getMessage());
            case UserBlockedException e -> new UserBlockedError(e.getMessage());
            default -> {
                log.error("Unexpected error sending invitation", error);
                throw new RuntimeException("Unexpected error during invitation", error);
            }
        };
    }
}
