package com.wilton.playground.league.casual.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.casual.controller.dto.CreateGroupPlaceholderPlayerInputGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.CreateGroupPlaceholderPlayerResponseGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.DeleteGroupPlaceholderPlayerResponseGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.GroupGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.GroupPlayerGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.RemoveGroupPlayerInputGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.RemoveGroupPlayerResponseGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.UpdateGroupPlaceholderPlayerInputGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.UpdateGroupPlaceholderPlayerResponseGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.error.GroupArchivedError;
import com.wilton.playground.league.casual.controller.dto.error.GroupNotFoundError;
import com.wilton.playground.league.casual.controller.dto.error.GroupPlayerNotFoundError;
import com.wilton.playground.league.casual.controller.dto.error.InsufficientGroupRoleError;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.domain.GroupPlayer;
import com.wilton.playground.league.casual.service.GroupPlayerService;
import com.wilton.playground.league.casual.service.GroupService;
import com.wilton.playground.league.casual.service.dto.CreateGroupPlaceholderPlayerRequest;
import com.wilton.playground.league.casual.service.dto.UpdateGroupPlaceholderPlayerRequest;
import com.wilton.playground.league.competition.controller.BatchUserResolver;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.GroupNotFoundException;
import com.wilton.playground.league.exception.GroupPlayerNotFoundException;
import com.wilton.playground.league.exception.InsufficientGroupRoleException;
import com.wilton.playground.league.shared.domain.PlayerStatus;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
public class GroupPlayerController {

    private final GroupPlayerService groupPlayerService;
    private final GroupService groupService;
    private final PlaygroundUserService playgroundUserService;
    private final ConversionService conversionService;

    @Autowired
    public GroupPlayerController(
            GroupPlayerService groupPlayerService,
            GroupService groupService,
            PlaygroundUserService playgroundUserService,
            ConversionService conversionService) {
        this.groupPlayerService = groupPlayerService;
        this.groupService = groupService;
        this.playgroundUserService = playgroundUserService;
        this.conversionService = conversionService;
    }

    // ============================================================================
    // Mutations
    // ============================================================================

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object createGroupPlaceholderPlayer(
            @Argument CreateGroupPlaceholderPlayerInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            GroupPlayer player = groupPlayerService.createPlaceholderPlayer(
                    conversionService.convert(input, CreateGroupPlaceholderPlayerRequest.class), principal);
            return new CreateGroupPlaceholderPlayerResponseGraphQLDto(toPlayerDto(player));
        } catch (GroupNotFoundException e) {
            return new GroupNotFoundError(e.getMessage(), input.groupId());
        } catch (GroupArchivedException e) {
            return new GroupArchivedError(e.getMessage(), e.getGroupId());
        } catch (InsufficientGroupRoleException e) {
            return new InsufficientGroupRoleError(e.getMessage(), e.getGroupId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object updateGroupPlaceholderPlayer(
            @Argument UpdateGroupPlaceholderPlayerInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            GroupPlayer player = groupPlayerService.updatePlaceholderPlayer(
                    conversionService.convert(input, UpdateGroupPlaceholderPlayerRequest.class), principal);
            return new UpdateGroupPlaceholderPlayerResponseGraphQLDto(toPlayerDto(player));
        } catch (GroupPlayerNotFoundException e) {
            return new GroupPlayerNotFoundError(e.getMessage(), input.playerId());
        } catch (GroupArchivedException e) {
            return new GroupArchivedError(e.getMessage(), e.getGroupId());
        } catch (InsufficientGroupRoleException e) {
            return new InsufficientGroupRoleError(e.getMessage(), e.getGroupId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object deleteGroupPlaceholderPlayer(
            @Argument Long playerId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            groupPlayerService.deletePlaceholderPlayer(playerId, principal);
            return new DeleteGroupPlaceholderPlayerResponseGraphQLDto(playerId);
        } catch (GroupPlayerNotFoundException e) {
            return new GroupPlayerNotFoundError(e.getMessage(), playerId);
        } catch (GroupArchivedException e) {
            return new GroupArchivedError(e.getMessage(), e.getGroupId());
        } catch (InsufficientGroupRoleException e) {
            return new InsufficientGroupRoleError(e.getMessage(), e.getGroupId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object removeGroupPlayer(
            @Argument RemoveGroupPlayerInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            GroupPlayer player = groupPlayerService.removeGroupPlayer(input.playerId(), principal);
            return new RemoveGroupPlayerResponseGraphQLDto(toPlayerDto(player));
        } catch (GroupPlayerNotFoundException e) {
            return new GroupPlayerNotFoundError(e.getMessage(), input.playerId());
        } catch (GroupArchivedException e) {
            return new GroupArchivedError(e.getMessage(), e.getGroupId());
        } catch (InsufficientGroupRoleException e) {
            return new InsufficientGroupRoleError(e.getMessage(), e.getGroupId());
        }
    }

    // ============================================================================
    // Field resolvers
    // ============================================================================

    @SchemaMapping(typeName = "Group", field = "players")
    public Window<GroupPlayerGraphQLDto> groupPlayers(
            GroupGraphQLDto source, @Argument PlayerStatus status, ScrollSubrange subrange) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Sort sort = Sort.by("id").ascending();
        return groupPlayerService
                .findPlayers(source.getId(), status, new Scrollable(position, limit, sort))
                .map(this::toPlayerDto);
    }

    @BatchMapping(typeName = "GroupPlayer", field = "group")
    public Map<GroupPlayerGraphQLDto, GroupGraphQLDto> groupPlayerGroup(List<GroupPlayerGraphQLDto> sources) {
        Map<Long, List<GroupPlayerGraphQLDto>> sourcesByGroupId = new HashMap<>();
        for (GroupPlayerGraphQLDto player : sources) {
            sourcesByGroupId
                    .computeIfAbsent(player.getGroupId(), _ -> new ArrayList<>())
                    .add(player);
        }
        Map<GroupPlayerGraphQLDto, GroupGraphQLDto> result = new HashMap<>();
        for (Group group : groupService.findAllByIds(sourcesByGroupId.keySet())) {
            GroupGraphQLDto dto = conversionService.convert(group, GroupGraphQLDto.class);
            for (GroupPlayerGraphQLDto src : sourcesByGroupId.get(group.getId())) {
                result.put(src, dto);
            }
        }
        for (GroupPlayerGraphQLDto src : sources) {
            result.putIfAbsent(src, null);
        }
        return result;
    }

    @BatchMapping(typeName = "GroupPlayer", field = "user")
    public Map<GroupPlayerGraphQLDto, UserGraphQLDto> groupPlayerUser(
            List<GroupPlayerGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return BatchUserResolver.resolveBatch(
                sources, GroupPlayerGraphQLDto::getUserId, principal, playgroundUserService, conversionService);
    }

    // ============================================================================
    // Helpers
    // ============================================================================

    private GroupPlayerGraphQLDto toPlayerDto(GroupPlayer player) {
        return conversionService.convert(player, GroupPlayerGraphQLDto.class);
    }
}
