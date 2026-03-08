package com.wilton.playground.core.controller;

import static com.wilton.playground.core.service.impl.GameServiceImpl.GAME_RESOURCE_NAME;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.controller.dto.error.GameNotFoundError;
import com.wilton.playground.common.controller.dto.error.UserNotFoundError;
import com.wilton.playground.common.core.GameRole;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.core.controller.dto.AddGameEditorInputGraphQLDto;
import com.wilton.playground.core.controller.dto.AddGameEditorResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.GameMemberGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveGameEditorInputGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveGameEditorResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.TransferGameOwnershipInputGraphQLDto;
import com.wilton.playground.core.controller.dto.TransferGameOwnershipResponseGraphQLDto;
import com.wilton.playground.core.domain.GameMember;
import com.wilton.playground.core.service.GameMemberService;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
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
public class GameMemberController {
    private final GameMemberService gameMemberService;
    private final PlaygroundUserService playgroundUserService;
    private final ConversionService conversionService;

    @Autowired
    public GameMemberController(
            GameMemberService gameMemberService,
            PlaygroundUserService playgroundUserService,
            ConversionService conversionService) {
        this.gameMemberService = gameMemberService;
        this.playgroundUserService = playgroundUserService;
        this.conversionService = conversionService;
    }

    @BatchMapping(typeName = "Game", field = "viewerGameRole")
    public Map<GameGraphQLDto, GameRole> viewerGameRole(
            List<GameGraphQLDto> games, @ContextValue(required = false) PlaygroundPrincipal principal) {
        // Use imperative loop — Collectors.toMap throws NPE on null values
        Map<GameGraphQLDto, GameRole> result = new HashMap<>();
        if (principal == null) {
            for (GameGraphQLDto game : games) {
                result.put(game, null);
            }
            return result;
        }

        Set<Long> gameIds = games.stream().map(GameGraphQLDto::getId).collect(Collectors.toSet());
        var membersByGame = gameMemberService.getMembersByGameIds(gameIds, principal.id());

        for (GameGraphQLDto game : games) {
            result.put(game, membersByGame.get(game.getId()));
        }
        return result;
    }

    @SchemaMapping(typeName = "Game", field = "members")
    public Window<GameMemberGraphQLDto> members(
            GameGraphQLDto game, ScrollSubrange subrange, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        ScrollPosition position = GraphQLScrollUtil.defaultScrollPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Sort sort = Sort.by("id").ascending();

        Window<GameMember> members =
                gameMemberService.getMembers(game.getId(), new Scrollable(position, limit, sort), principal);
        return members.map(this::toDto);
    }

    @BatchMapping(typeName = "GameMember", field = "user")
    public Map<GameMemberGraphQLDto, UserGraphQLDto> gameMemberUser(
            List<GameMemberGraphQLDto> members, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<String> userIds =
                members.stream().map(GameMemberGraphQLDto::getUserId).collect(Collectors.toSet());

        Map<GameMemberGraphQLDto, UserGraphQLDto> response = new HashMap<>();
        Map<String, List<GameMemberGraphQLDto>> membersByUserId = new HashMap<>();
        for (GameMemberGraphQLDto member : members) {
            membersByUserId
                    .computeIfAbsent(member.getUserId(), unused -> new ArrayList<>())
                    .add(member);
        }

        ScrollPosition position = ScrollPosition.offset();
        Limit limit = GraphQLScrollUtil.defaultLimit();
        Sort sort = Sort.by("id").ascending();

        boolean hasNext;
        do {
            Window<PlaygroundUser> window =
                    playgroundUserService.getUsers(userIds, new Scrollable(position, limit, sort), principal);

            for (PlaygroundUser user : window) {
                UserGraphQLDto userDto = conversionService.convert(user, UserGraphQLDto.class);
                List<GameMemberGraphQLDto> sources = membersByUserId.get(user.getId());
                if (sources != null) {
                    sources.forEach(m -> response.put(m, userDto));
                }
            }

            hasNext = window.hasNext();
            if (hasNext) {
                position = window.positionAt(window.size() - 1);
            }
        } while (hasNext);

        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object addGameEditor(
            @Argument AddGameEditorInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            GameMember member = gameMemberService.addEditor(input.gameId(), input.userId(), principal);
            AddGameEditorResponseGraphQLDto response = new AddGameEditorResponseGraphQLDto();
            response.setGameMember(toDto(member));
            return response;
        } catch (ResourceNotFoundException e) {
            return e.getResourceName().equals(GAME_RESOURCE_NAME)
                    ? new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue())
                    : new UserNotFoundError(e.getMessage(), (String) e.getFieldValue());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object removeGameEditor(
            @Argument RemoveGameEditorInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            GameMember member = gameMemberService.removeEditor(input.gameId(), input.userId(), principal);
            RemoveGameEditorResponseGraphQLDto response = new RemoveGameEditorResponseGraphQLDto();
            response.setId(member.getId());
            return response;
        } catch (ResourceNotFoundException e) {
            return e.getResourceName().equals(GAME_RESOURCE_NAME)
                    ? new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue())
                    : new UserNotFoundError(e.getMessage(), (String) e.getFieldValue());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object transferGameOwnership(
            @Argument TransferGameOwnershipInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            GameMember member = gameMemberService.transferOwnership(input.gameId(), input.userId(), principal);
            TransferGameOwnershipResponseGraphQLDto response = new TransferGameOwnershipResponseGraphQLDto();
            response.setGameMember(toDto(member));
            return response;
        } catch (ResourceNotFoundException e) {
            return e.getResourceName().equals(GAME_RESOURCE_NAME)
                    ? new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue())
                    : new UserNotFoundError(e.getMessage(), (String) e.getFieldValue());
        }
    }

    private GameMemberGraphQLDto toDto(GameMember member) {
        GameMemberGraphQLDto dto = new GameMemberGraphQLDto();
        dto.setId(member.getId());
        dto.setUserId(member.getUser().getId());
        dto.setRole(member.getRole());
        return dto;
    }
}
