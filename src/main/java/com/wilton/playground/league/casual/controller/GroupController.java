package com.wilton.playground.league.casual.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.repository.UniqueIndexes;
import com.wilton.playground.common.security.PlaygroundPrincipal;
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
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.service.GroupService;
import com.wilton.playground.league.casual.service.dto.CreateGroupRequest;
import com.wilton.playground.league.casual.service.dto.UpdateGroupRequest;
import com.wilton.playground.league.competition.controller.BatchUserResolver;
import com.wilton.playground.league.competition.controller.dto.GameSort;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.domain.Membership;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.service.Communities;
import com.wilton.playground.league.shared.service.MembershipService;
import com.wilton.playground.league.shared.service.MembershipService.MembershipState;
import com.wilton.playground.notification.controller.dto.ChatRoomGraphQLDto;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.service.ChatRoomService;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.service.PlaygroundUserService;
import jakarta.validation.Valid;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.dao.DataIntegrityViolationException;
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
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
class GroupController {

    private final GroupService groupService;
    private final MembershipService membershipService;
    private final ChatRoomService chatRoomService;
    private final PlaygroundUserService playgroundUserService;
    private final ConversionService conversionService;
    private final GameGraphQLDtoFactory gameGraphQLDtoFactory;

    @Autowired
    GroupController(
            GroupService groupService,
            MembershipService membershipService,
            ChatRoomService chatRoomService,
            PlaygroundUserService playgroundUserService,
            ConversionService conversionService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory) {
        this.groupService = groupService;
        this.membershipService = membershipService;
        this.chatRoomService = chatRoomService;
        this.playgroundUserService = playgroundUserService;
        this.conversionService = conversionService;
        this.gameGraphQLDtoFactory = gameGraphQLDtoFactory;
    }

    @PreAuthorize("isAuthenticated()")
    @QueryMapping
    public GroupGraphQLDto group(@Argument Long id, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return groupService.findReadable(id, principal).map(this::toGroupDto).orElse(null);
    }

    @PreAuthorize("isAuthenticated()")
    @QueryMapping
    public Window<GroupGraphQLDto> myGroups(
            @Argument MembershipRole role,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Sort sort = Sort.by("id").descending();
        return groupService
                .findMyGroups(principal, role, new Scrollable(position, limit, sort))
                .map(this::toGroupDto);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object createGroup(
            @Argument @Valid CreateGroupInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        CreateGroupRequest request = conversionService.convert(input, CreateGroupRequest.class);
        Group group;
        try {
            group = groupService.createGroup(request, principal);
        } catch (DataIntegrityViolationException e) {
            if (!UniqueIndexes.isViolated(Communities.REQUEST_INDEX, e)) {
                throw e;
            }
            group = groupService.findCreatedGroup(request, principal).orElseThrow(() -> e);
        }
        return new CreateGroupResponseGraphQLDto(toGroupDto(group));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object updateGroup(
            @Argument UpdateGroupInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Group group = groupService.updateGroup(conversionService.convert(input, UpdateGroupRequest.class), principal);
        return new UpdateGroupResponseGraphQLDto(toGroupDto(group));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object archiveGroup(@Argument Long groupId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Group group = groupService.archiveGroup(groupId, principal);
        return new ArchiveGroupResponseGraphQLDto(toGroupDto(group));
    }

    @SchemaMapping(typeName = "Group", field = "members")
    public Window<GroupMembershipGraphQLDto> groupMembers(
            GroupGraphQLDto source,
            @Argument MembershipRole role,
            @Argument GroupMembershipStatus status,
            ScrollSubrange subrange,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Sort sort = Sort.by("id").ascending();
        MembershipState state =
                status == GroupMembershipStatus.DEPARTED ? MembershipState.DEPARTED : MembershipState.ACTIVE;
        return membershipService
                .findMembers(
                        CommunityKind.GROUP,
                        source.getId(),
                        role,
                        state,
                        new Scrollable(position, limit, sort),
                        principal)
                .map(this::toMembershipDto);
    }

    @SchemaMapping(typeName = "Group", field = "games")
    public Window<GameGraphQLDto> groupGames(
            GroupGraphQLDto source,
            @Argument GameStatus status,
            @Argument GameSort sort,
            ScrollSubrange subrange,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        Scrollable scrollable = new Scrollable(
                GraphQLScrollUtil.defaultKeysetPosition(subrange),
                GraphQLScrollUtil.defaultLimit(subrange),
                GameSort.toSort(sort));
        Window<Game> games = groupService.findGamesForGroup(source.getId(), status, scrollable, principal);
        Map<Long, GameGraphQLDto> dtosById = gameGraphQLDtoFactory.createMap(games.getContent());
        return games.map(game -> dtosById.get(game.getId()));
    }

    @BatchMapping(typeName = "Group", field = "chatRoom")
    public Map<GroupGraphQLDto, ChatRoomGraphQLDto> groupChatRoom(
            List<GroupGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<Long> groupIds = new HashSet<>();
        for (GroupGraphQLDto group : sources) {
            groupIds.add(group.getId());
        }
        Map<Long, ChatRoom> roomsByGroupId =
                chatRoomService.findCommunityRoomsWhereMember(groupIds, SecurityUtil.signedInId(principal));
        Map<GroupGraphQLDto, ChatRoomGraphQLDto> result = new HashMap<>();
        for (GroupGraphQLDto group : sources) {
            ChatRoom chatRoom = roomsByGroupId.get(group.getId());
            result.put(group, chatRoom != null ? conversionService.convert(chatRoom, ChatRoomGraphQLDto.class) : null);
        }
        return result;
    }

    @BatchMapping(typeName = "Group", field = "viewerMembership")
    public Map<GroupGraphQLDto, GroupMembershipGraphQLDto> viewerMembership(
            List<GroupGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<Long> groupIds = new HashSet<>();
        for (GroupGraphQLDto group : sources) {
            groupIds.add(group.getId());
        }
        Map<Long, Membership> byGroupId =
                principal == null ? Map.of() : membershipService.findActive(groupIds, principal.id());
        Map<GroupGraphQLDto, GroupMembershipGraphQLDto> result = new HashMap<>();
        for (GroupGraphQLDto group : sources) {
            Membership membership = byGroupId.get(group.getId());
            result.put(group, membership != null ? toMembershipDto(membership) : null);
        }
        return result;
    }

    @BatchMapping(typeName = "Group", field = "createdBy")
    public Map<GroupGraphQLDto, UserGraphQLDto> groupCreatedBy(
            List<GroupGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return BatchUserResolver.resolveBatch(
                sources, GroupGraphQLDto::getCreatedByUserId, principal, playgroundUserService, conversionService);
    }

    private GroupGraphQLDto toGroupDto(Group group) {
        return conversionService.convert(group, GroupGraphQLDto.class);
    }

    private GroupMembershipGraphQLDto toMembershipDto(Membership membership) {
        return conversionService.convert(membership, GroupMembershipGraphQLDto.class);
    }
}
