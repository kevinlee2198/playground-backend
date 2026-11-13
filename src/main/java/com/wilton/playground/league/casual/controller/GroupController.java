package com.wilton.playground.league.casual.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.league.casual.controller.dto.ArchiveGroupResponseGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.CreateGroupInputGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.CreateGroupResponseGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.GroupGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.GroupMembershipGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.GroupMembershipStatus;
import com.wilton.playground.league.casual.controller.dto.UpdateGroupInputGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.UpdateGroupResponseGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.error.GroupArchivedError;
import com.wilton.playground.league.casual.controller.dto.error.GroupNotFoundError;
import com.wilton.playground.league.casual.controller.dto.error.InsufficientGroupRoleError;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.domain.GroupMembership;
import com.wilton.playground.league.casual.domain.GroupRole;
import com.wilton.playground.league.casual.service.GroupMembershipService;
import com.wilton.playground.league.casual.service.GroupMembershipService.MembershipState;
import com.wilton.playground.league.casual.service.GroupService;
import com.wilton.playground.league.casual.service.dto.CreateGroupRequest;
import com.wilton.playground.league.casual.service.dto.UpdateGroupRequest;
import com.wilton.playground.league.competition.controller.BatchUserResolver;
import com.wilton.playground.league.competition.controller.dto.GameSort;
import com.wilton.playground.league.competition.controller.dto.error.InvalidTimezoneError;
import com.wilton.playground.league.competition.controller.dto.error.SlugUnavailableError;
import com.wilton.playground.league.competition.controller.dto.error.StaleWriteError;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.GroupNotFoundException;
import com.wilton.playground.league.exception.InvalidTimezoneException;
import com.wilton.playground.league.exception.SlugUnavailableException;
import com.wilton.playground.league.exception.StaleWriteException;
import com.wilton.playground.notification.controller.dto.ChatRoomGraphQLDto;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.service.ChatRoomService;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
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
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class GroupController {

    private final GroupService groupService;
    private final GroupMembershipService groupMembershipService;
    private final ChatRoomService chatRoomService;
    private final PlaygroundUserService playgroundUserService;
    private final ConversionService conversionService;
    private final GameGraphQLDtoFactory gameGraphQLDtoFactory;

    @Autowired
    public GroupController(
            GroupService groupService,
            GroupMembershipService groupMembershipService,
            ChatRoomService chatRoomService,
            PlaygroundUserService playgroundUserService,
            ConversionService conversionService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory) {
        this.groupService = groupService;
        this.groupMembershipService = groupMembershipService;
        this.chatRoomService = chatRoomService;
        this.playgroundUserService = playgroundUserService;
        this.conversionService = conversionService;
        this.gameGraphQLDtoFactory = gameGraphQLDtoFactory;
    }

    // ============================================================================
    // Queries — member-only (the service's live Cerbos read check is the gate)
    // ============================================================================

    @QueryMapping
    public GroupGraphQLDto group(@Argument String idOrSlug, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return groupService
                .resolveByIdOrSlug(idOrSlug, principal)
                .map(this::toGroupDto)
                .orElse(null);
    }

    @PreAuthorize("isAuthenticated()")
    @QueryMapping
    public Window<GroupGraphQLDto> myGroups(
            @Argument GroupRole role, ScrollSubrange subrange, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Sort sort = Sort.by("id").descending();
        return groupService
                .findMyGroups(principal, role, new Scrollable(position, limit, sort))
                .map(this::toGroupDto);
    }

    // ============================================================================
    // Mutations
    // ============================================================================

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object createGroup(
            @Argument CreateGroupInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Group group =
                    groupService.createGroup(conversionService.convert(input, CreateGroupRequest.class), principal);
            return new CreateGroupResponseGraphQLDto(toGroupDto(group));
        } catch (InvalidTimezoneException e) {
            return new InvalidTimezoneError(e.getMessage(), input.timezone());
        } catch (SlugUnavailableException e) {
            return new SlugUnavailableError(e.getMessage(), e.getSlug());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object updateGroup(
            @Argument UpdateGroupInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Group group =
                    groupService.updateGroup(conversionService.convert(input, UpdateGroupRequest.class), principal);
            return new UpdateGroupResponseGraphQLDto(toGroupDto(group));
        } catch (GroupNotFoundException e) {
            return new GroupNotFoundError(e.getMessage(), input.groupId());
        } catch (GroupArchivedException e) {
            return new GroupArchivedError(e.getMessage(), input.groupId());
        } catch (InvalidTimezoneException e) {
            return new InvalidTimezoneError(e.getMessage(), input.timezone());
        } catch (AccessDeniedException e) {
            return new InsufficientGroupRoleError(e.getMessage(), input.groupId());
        } catch (StaleWriteException e) {
            return new StaleWriteError(e.getMessage(), "Group", input.groupId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object archiveGroup(@Argument Long groupId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Group group = groupService.archiveGroup(groupId, principal);
            return new ArchiveGroupResponseGraphQLDto(toGroupDto(group));
        } catch (GroupNotFoundException e) {
            return new GroupNotFoundError(e.getMessage(), groupId);
        } catch (AccessDeniedException e) {
            return new InsufficientGroupRoleError(e.getMessage(), groupId);
        }
    }

    // ============================================================================
    // Field resolvers — Group
    // ============================================================================

    @SchemaMapping(typeName = "Group", field = "members")
    public Window<GroupMembershipGraphQLDto> groupMembers(
            GroupGraphQLDto source,
            @Argument GroupRole role,
            @Argument GroupMembershipStatus status,
            ScrollSubrange subrange) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Sort sort = Sort.by("id").ascending();
        MembershipState state =
                status == GroupMembershipStatus.DEPARTED ? MembershipState.DEPARTED : MembershipState.ACTIVE;
        return groupMembershipService
                .findMembers(source.getId(), role, state, new Scrollable(position, limit, sort))
                .map(this::toMembershipDto);
    }

    @SchemaMapping(typeName = "Group", field = "games")
    public Window<GameGraphQLDto> groupGames(
            GroupGraphQLDto source,
            @Argument GameStatus status,
            @Argument GameSort sort,
            ScrollSubrange subrange,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        PlaygroundPrincipal effective = principal != null ? principal : SecurityUtil.getAnonymousUser();
        Scrollable scrollable = new Scrollable(
                GraphQLScrollUtil.defaultKeysetPosition(subrange),
                GraphQLScrollUtil.defaultLimit(subrange),
                GameSort.toSort(sort));
        Window<Game> games = groupService.findGamesForGroup(source.getId(), status, scrollable, effective);
        Map<Long, GameGraphQLDto> dtosById = gameGraphQLDtoFactory.createMap(games.getContent());
        return games.map(game -> dtosById.get(game.getId()));
    }

    @BatchMapping(typeName = "Group", field = "chatRoom")
    public Map<GroupGraphQLDto, ChatRoomGraphQLDto> groupChatRoom(
            List<GroupGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<Long> chatRoomIds = new HashSet<>();
        for (GroupGraphQLDto group : sources) {
            if (group.getChatRoomId() != null) {
                chatRoomIds.add(group.getChatRoomId());
            }
        }
        Map<Long, ChatRoom> roomsById =
                chatRoomService.findRoomsWhereMember(chatRoomIds, principal != null ? principal.id() : null);
        Map<GroupGraphQLDto, ChatRoomGraphQLDto> result = new HashMap<>();
        for (GroupGraphQLDto group : sources) {
            ChatRoom chatRoom = group.getChatRoomId() != null ? roomsById.get(group.getChatRoomId()) : null;
            result.put(group, chatRoom != null ? conversionService.convert(chatRoom, ChatRoomGraphQLDto.class) : null);
        }
        return result;
    }

    @BatchMapping(typeName = "Group", field = "viewerIsAdmin")
    public Map<GroupGraphQLDto, Boolean> viewerIsAdmin(
            List<GroupGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return resolveFromViewerMembership(
                sources, principal, false, membership -> membership != null && membership.getRole() == GroupRole.ADMIN);
    }

    @BatchMapping(typeName = "Group", field = "viewerMembership")
    public Map<GroupGraphQLDto, GroupMembershipGraphQLDto> viewerMembership(
            List<GroupGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return resolveFromViewerMembership(
                sources, principal, null, membership -> membership != null ? toMembershipDto(membership) : null);
    }

    @BatchMapping(typeName = "Group", field = "createdBy")
    public Map<GroupGraphQLDto, UserGraphQLDto> groupCreatedBy(
            List<GroupGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return BatchUserResolver.resolveBatch(
                sources, GroupGraphQLDto::getCreatedByUserId, principal, playgroundUserService, conversionService);
    }

    // ============================================================================
    // Helpers
    // ============================================================================

    private GroupGraphQLDto toGroupDto(Group group) {
        return conversionService.convert(group, GroupGraphQLDto.class);
    }

    private GroupMembershipGraphQLDto toMembershipDto(GroupMembership membership) {
        return conversionService.convert(membership, GroupMembershipGraphQLDto.class);
    }

    private <V> Map<GroupGraphQLDto, V> resolveFromViewerMembership(
            List<GroupGraphQLDto> sources,
            PlaygroundPrincipal principal,
            V anonymousValue,
            Function<GroupMembership, V> mapper) {
        Map<GroupGraphQLDto, V> result = new HashMap<>();
        if (principal == null || SecurityConstants.ANONYMOUS_USER_ID.equals(principal.id())) {
            for (GroupGraphQLDto group : sources) {
                result.put(group, anonymousValue);
            }
            return result;
        }
        Set<Long> groupIds = new HashSet<>();
        for (GroupGraphQLDto group : sources) {
            groupIds.add(group.getId());
        }
        Map<Long, GroupMembership> byGroupId =
                groupMembershipService.findActiveForUserByGroups(groupIds, principal.id());
        for (GroupGraphQLDto group : sources) {
            result.put(group, mapper.apply(byGroupId.get(group.getId())));
        }
        return result;
    }
}
