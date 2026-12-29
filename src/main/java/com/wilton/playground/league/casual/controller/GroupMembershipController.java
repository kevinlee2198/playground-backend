package com.wilton.playground.league.casual.controller;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.casual.controller.dto.AddGroupMemberInputGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.AddGroupMemberResponseGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.DemoteFromGroupAdminResponseGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.GroupGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.GroupMemberTargetInputGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.GroupMembershipGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.LeaveGroupResponseGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.PromoteToGroupAdminResponseGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.RemoveGroupMemberResponseGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.error.GroupArchivedError;
import com.wilton.playground.league.casual.controller.dto.error.GroupNotFoundError;
import com.wilton.playground.league.casual.controller.dto.error.InsufficientGroupRoleError;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.service.GroupService;
import com.wilton.playground.league.competition.controller.BatchUserResolver;
import com.wilton.playground.league.competition.controller.dto.error.LastAdminError;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.GroupNotFoundException;
import com.wilton.playground.league.exception.LastAdminException;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.domain.Membership;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.service.MembershipService;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
class GroupMembershipController {

    private final MembershipService membershipService;
    private final GroupService groupService;
    private final PlaygroundUserService playgroundUserService;
    private final ConversionService conversionService;

    @Autowired
    GroupMembershipController(
            MembershipService membershipService,
            GroupService groupService,
            PlaygroundUserService playgroundUserService,
            ConversionService conversionService) {
        this.membershipService = membershipService;
        this.groupService = groupService;
        this.playgroundUserService = playgroundUserService;
        this.conversionService = conversionService;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object addGroupMember(
            @Argument AddGroupMemberInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        if (input.recipient() == null || input.recipient().userId() == null) {
            throw new UnsupportedOperationException("Email-based addGroupMember must go through sendInvitations");
        }
        try {
            MembershipRole role = Objects.requireNonNullElse(input.role(), MembershipRole.MEMBER);
            Membership membership = membershipService.add(
                    CommunityKind.GROUP, input.groupId(), input.recipient().userId(), role, principal);
            return new AddGroupMemberResponseGraphQLDto(toMembershipDto(membership));
        } catch (GroupNotFoundException e) {
            return new GroupNotFoundError(e.getMessage(), input.groupId());
        } catch (GroupArchivedException e) {
            return new GroupArchivedError(e.getMessage(), input.groupId());
        } catch (AccessDeniedException e) {
            return new InsufficientGroupRoleError(e.getMessage(), input.groupId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object promoteToGroupAdmin(
            @Argument GroupMemberTargetInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Membership membership = membershipService.changeRole(
                    CommunityKind.GROUP, input.groupId(), input.userId(), MembershipRole.ADMIN, principal);
            return new PromoteToGroupAdminResponseGraphQLDto(toMembershipDto(membership));
        } catch (GroupNotFoundException e) {
            return new GroupNotFoundError(e.getMessage(), input.groupId());
        } catch (AccessDeniedException e) {
            return new InsufficientGroupRoleError(e.getMessage(), input.groupId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object demoteFromGroupAdmin(
            @Argument GroupMemberTargetInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Membership membership = membershipService.changeRole(
                    CommunityKind.GROUP, input.groupId(), input.userId(), MembershipRole.MEMBER, principal);
            return new DemoteFromGroupAdminResponseGraphQLDto(toMembershipDto(membership));
        } catch (GroupNotFoundException e) {
            return new GroupNotFoundError(e.getMessage(), input.groupId());
        } catch (AccessDeniedException e) {
            return new InsufficientGroupRoleError(e.getMessage(), input.groupId());
        } catch (LastAdminException e) {
            return new LastAdminError(e.getMessage(), null, null, input.groupId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object removeGroupMember(
            @Argument GroupMemberTargetInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Membership membership =
                    membershipService.remove(CommunityKind.GROUP, input.groupId(), input.userId(), principal);
            return new RemoveGroupMemberResponseGraphQLDto(toMembershipDto(membership));
        } catch (GroupNotFoundException e) {
            return new GroupNotFoundError(e.getMessage(), input.groupId());
        } catch (AccessDeniedException e) {
            return new InsufficientGroupRoleError(e.getMessage(), input.groupId());
        } catch (LastAdminException e) {
            return new LastAdminError(e.getMessage(), null, null, input.groupId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object leaveGroup(@Argument Long groupId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Membership membership = membershipService.leave(CommunityKind.GROUP, groupId, principal);
            return new LeaveGroupResponseGraphQLDto(toMembershipDto(membership));
        } catch (GroupNotFoundException e) {
            return new GroupNotFoundError(e.getMessage(), groupId);
        } catch (LastAdminException e) {
            return new LastAdminError(e.getMessage(), null, null, groupId);
        }
    }

    @BatchMapping(typeName = "GroupMembership", field = "group")
    public Map<GroupMembershipGraphQLDto, GroupGraphQLDto> membershipGroup(
            List<GroupMembershipGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<Long> groupIds = new HashSet<>();
        Map<Long, List<GroupMembershipGraphQLDto>> sourcesByGroupId = new HashMap<>();
        for (GroupMembershipGraphQLDto membership : sources) {
            groupIds.add(membership.getGroupId());
            sourcesByGroupId
                    .computeIfAbsent(membership.getGroupId(), _ -> new ArrayList<>())
                    .add(membership);
        }
        Map<GroupMembershipGraphQLDto, GroupGraphQLDto> result = new HashMap<>();
        for (Group group : groupService.findReadableByIds(groupIds, principal).values()) {
            GroupGraphQLDto dto = conversionService.convert(group, GroupGraphQLDto.class);
            List<GroupMembershipGraphQLDto> matching = sourcesByGroupId.get(group.getId());
            if (matching != null) {
                for (GroupMembershipGraphQLDto src : matching) {
                    result.put(src, dto);
                }
            }
        }
        for (GroupMembershipGraphQLDto src : sources) {
            result.putIfAbsent(src, null);
        }
        return result;
    }

    @BatchMapping(typeName = "GroupMembership", field = "user")
    public Map<GroupMembershipGraphQLDto, UserGraphQLDto> membershipUser(
            List<GroupMembershipGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return BatchUserResolver.resolveBatch(
                sources, GroupMembershipGraphQLDto::getUserId, principal, playgroundUserService, conversionService);
    }

    @BatchMapping(typeName = "GroupMembership", field = "invitedBy")
    public Map<GroupMembershipGraphQLDto, UserGraphQLDto> membershipInvitedBy(
            List<GroupMembershipGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return BatchUserResolver.resolveBatch(
                sources,
                GroupMembershipGraphQLDto::getInvitedByUserId,
                principal,
                playgroundUserService,
                conversionService);
    }

    private GroupMembershipGraphQLDto toMembershipDto(Membership membership) {
        return conversionService.convert(membership, GroupMembershipGraphQLDto.class);
    }
}
