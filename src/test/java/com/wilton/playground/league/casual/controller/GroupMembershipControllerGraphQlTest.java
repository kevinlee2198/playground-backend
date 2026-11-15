package com.wilton.playground.league.casual.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.league.casual.controller.dto.GroupMembershipGraphQLDto;
import com.wilton.playground.league.casual.domain.GroupMembership;
import com.wilton.playground.league.casual.domain.GroupRole;
import com.wilton.playground.league.casual.service.GroupMembershipService;
import com.wilton.playground.league.casual.service.GroupService;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.GroupNotFoundException;
import com.wilton.playground.league.exception.LastAdminException;
import com.wilton.playground.user.service.PlaygroundUserService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Controller-level coverage for the membership mutations' union branches — most importantly the
 * {@code addGroupMember} authorization denial (PR-7 lesson) and the {@code LastAdminError.groupId}
 * slot added for Groups.
 */
@GraphQlTest(GroupMembershipController.class)
class GroupMembershipControllerGraphQlTest extends AbstractGraphQlTest {

    private static final Long GROUP_ID = 99L;
    private static final Long TARGET_USER_ID = 500L;

    @MockitoBean
    private GroupMembershipService groupMembershipService;

    @MockitoBean
    private GroupService groupService;

    @MockitoBean
    private PlaygroundUserService playgroundUserService;

    @MockitoBean
    private ConversionService conversionService;

    private static GroupMembershipGraphQLDto membershipDto(GroupRole role) {
        GroupMembershipGraphQLDto dto = new GroupMembershipGraphQLDto();
        dto.setId(321L);
        dto.setGroupId(GROUP_ID);
        dto.setUserId(TARGET_USER_ID);
        dto.setRole(role);
        return dto;
    }

    @Test
    void addGroupMember_nonAdmin_returnsInsufficientGroupRoleError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(groupMembershipService.addMember(any(), any(), any(GroupRole.class), any(PlaygroundPrincipal.class)))
                .thenThrow(new AccessDeniedException("not a group admin"));

        graphQlTester
                .document("""
                        mutation {
                          addGroupMember(input: { groupId: "99", recipient: { userId: "500" } }) {
                            __typename
                            ... on InsufficientGroupRoleError { message groupId }
                          }
                        }
                        """)
                .execute()
                .path("addGroupMember.__typename")
                .entity(String.class)
                .isEqualTo("InsufficientGroupRoleError")
                .path("addGroupMember.groupId")
                .entity(String.class)
                .isEqualTo("99");
    }

    @Test
    void addGroupMember_archived_returnsGroupArchivedError_echoingInputId() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(groupMembershipService.addMember(any(), any(), any(GroupRole.class), any(PlaygroundPrincipal.class)))
                .thenThrow(new GroupArchivedException(7L));

        graphQlTester
                .document("""
                        mutation {
                          addGroupMember(input: { groupId: "99", recipient: { userId: "500" } }) {
                            __typename
                            ... on GroupArchivedError { message groupId }
                          }
                        }
                        """)
                .execute()
                .path("addGroupMember.__typename")
                .entity(String.class)
                .isEqualTo("GroupArchivedError")
                .path("addGroupMember.groupId")
                .entity(String.class)
                .isEqualTo("99")
                .path("addGroupMember.message")
                .entity(String.class)
                .isEqualTo("Group 7 is archived");
    }

    @Test
    void addGroupMember_admin_returnsMembership() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(groupMembershipService.addMember(any(), any(), any(GroupRole.class), any(PlaygroundPrincipal.class)))
                .thenReturn(new GroupMembership());
        when(conversionService.convert(any(GroupMembership.class), eq(GroupMembershipGraphQLDto.class)))
                .thenReturn(membershipDto(GroupRole.MEMBER));

        graphQlTester
                .document("""
                        mutation {
                          addGroupMember(input: { groupId: "99", recipient: { userId: "500" } }) {
                            __typename
                            ... on AddGroupMemberResponse { membership { id role } }
                          }
                        }
                        """)
                .execute()
                .path("addGroupMember.__typename")
                .entity(String.class)
                .isEqualTo("AddGroupMemberResponse")
                .path("addGroupMember.membership.role")
                .entity(String.class)
                .isEqualTo("MEMBER");
    }

    @Test
    void demoteFromGroupAdmin_soleAdmin_returnsLastAdminErrorWithGroupId() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(groupMembershipService.demoteFromGroupAdmin(any(), any(), any(PlaygroundPrincipal.class)))
                .thenThrow(new LastAdminException("Group", GROUP_ID));

        graphQlTester
                .document("""
                        mutation {
                          demoteFromGroupAdmin(input: { groupId: "99", userId: "500" }) {
                            __typename
                            ... on LastAdminError { message organizationId leagueId groupId }
                          }
                        }
                        """)
                .execute()
                .path("demoteFromGroupAdmin.__typename")
                .entity(String.class)
                .isEqualTo("LastAdminError")
                .path("demoteFromGroupAdmin.groupId")
                .entity(String.class)
                .isEqualTo("99")
                .path("demoteFromGroupAdmin.organizationId")
                .valueIsNull()
                .path("demoteFromGroupAdmin.leagueId")
                .valueIsNull();
    }

    @Test
    void leaveGroup_soleAdmin_returnsLastAdminError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(groupMembershipService.leaveGroup(any(), any(PlaygroundPrincipal.class)))
                .thenThrow(new LastAdminException("Group", GROUP_ID));

        graphQlTester
                .document("""
                        mutation {
                          leaveGroup(groupId: "99") {
                            __typename
                            ... on LastAdminError { message groupId }
                          }
                        }
                        """)
                .execute()
                .path("leaveGroup.__typename")
                .entity(String.class)
                .isEqualTo("LastAdminError")
                .path("leaveGroup.groupId")
                .entity(String.class)
                .isEqualTo("99");
    }

    @Test
    void removeGroupMember_unknownGroup_returnsGroupNotFoundError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(groupMembershipService.removeGroupMember(any(), any(), any(PlaygroundPrincipal.class)))
                .thenThrow(new GroupNotFoundException(GROUP_ID));

        graphQlTester
                .document("""
                        mutation {
                          removeGroupMember(input: { groupId: "99", userId: "500" }) {
                            __typename
                            ... on GroupNotFoundError { message groupId }
                          }
                        }
                        """)
                .execute()
                .path("removeGroupMember.__typename")
                .entity(String.class)
                .isEqualTo("GroupNotFoundError")
                .path("removeGroupMember.groupId")
                .entity(String.class)
                .isEqualTo("99");
    }
}
