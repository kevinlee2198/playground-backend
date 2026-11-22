package com.wilton.playground.core.controller;

import static com.wilton.playground.core.service.impl.GameServiceImpl.GAME_RESOURCE_NAME;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.controller.dto.error.GameNotFoundError;
import com.wilton.playground.common.controller.dto.error.UserNotFoundError;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.common.shared.GameRole;
import com.wilton.playground.core.controller.dto.AddGameEditorInputGraphQLDto;
import com.wilton.playground.core.controller.dto.AddGameEditorResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.GameMemberGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveGameEditorInputGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveGameEditorResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.TransferGameOwnershipInputGraphQLDto;
import com.wilton.playground.core.controller.dto.TransferGameOwnershipResponseGraphQLDto;
import com.wilton.playground.core.domain.GameMember;
import com.wilton.playground.core.repository.GameMemberRepository;
import com.wilton.playground.core.service.GameMemberService;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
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
    private final GameMemberRepository gameMemberRepository;

    @Autowired
    public GameMemberController(GameMemberService gameMemberService, GameMemberRepository gameMemberRepository) {
        this.gameMemberService = gameMemberService;
        this.gameMemberRepository = gameMemberRepository;
    }

    @SchemaMapping(typeName = "Game", field = "members")
    public Window<GameMemberGraphQLDto> members(GameGraphQLDto game, ScrollSubrange subrange) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Sort sort = Sort.by("id").ascending();

        Window<GameMember> members = gameMemberService.getMembers(game.getId(), new Scrollable(position, limit, sort));
        return members.map(this::toDto);
    }

    /** The viewer's per-game management role (OWNER/EDITOR); null when none or anonymous. */
    @BatchMapping(typeName = "Game", field = "viewerGameRole")
    public Map<GameGraphQLDto, GameRole> viewerGameRole(
            List<GameGraphQLDto> games, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Map<GameGraphQLDto, GameRole> out = new HashMap<>();
        if (principal == null || SecurityConstants.ANONYMOUS_USER_ID.equals(principal.id())) {
            for (GameGraphQLDto game : games) {
                out.put(game, null);
            }
            return out;
        }
        Set<Long> gameIds = new HashSet<>();
        for (GameGraphQLDto game : games) {
            gameIds.add(game.getId());
        }
        Map<Long, GameRole> roleByGameId = new HashMap<>();
        for (GameMember member : gameMemberRepository.findByGame_IdInAndUser_Id(gameIds, principal.id())) {
            roleByGameId.put(member.getGame().getId(), member.getRole());
        }
        for (GameGraphQLDto game : games) {
            out.put(game, roleByGameId.get(game.getId()));
        }
        return out;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object addGameEditor(
            @Argument AddGameEditorInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            GameMember member = gameMemberService.addEditor(input.gameId(), input.userId(), principal);
            return new AddGameEditorResponseGraphQLDto(toDto(member));
        } catch (ResourceNotFoundException e) {
            return mapGameOrUserNotFound(e);
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object removeGameEditor(
            @Argument RemoveGameEditorInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            GameMember member = gameMemberService.removeEditor(input.gameId(), input.userId(), principal);
            return new RemoveGameEditorResponseGraphQLDto(member.getId());
        } catch (ResourceNotFoundException e) {
            return mapGameOrUserNotFound(e);
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object transferGameOwnership(
            @Argument TransferGameOwnershipInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            GameMember member = gameMemberService.transferOwnership(input.gameId(), input.userId(), principal);
            return new TransferGameOwnershipResponseGraphQLDto(toDto(member));
        } catch (ResourceNotFoundException e) {
            return mapGameOrUserNotFound(e);
        }
    }

    private Object mapGameOrUserNotFound(ResourceNotFoundException e) {
        if (GAME_RESOURCE_NAME.equals(e.getResourceName())) {
            return new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
        }
        return new UserNotFoundError(e.getMessage(), (Long) e.getFieldValue());
    }

    private GameMemberGraphQLDto toDto(GameMember member) {
        return new GameMemberGraphQLDto(member.getId(), member.getUser().getId(), member.getRole());
    }
}
