package com.wilton.playground.league.casual.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.league.casual.controller.dto.GroupPlayerGraphQLDto;
import com.wilton.playground.league.casual.domain.GroupPlayer;
import com.wilton.playground.league.casual.service.GroupPlayerService;
import com.wilton.playground.league.casual.service.GroupService;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.GroupPlayerNotFoundException;
import com.wilton.playground.league.exception.InsufficientGroupRoleException;
import com.wilton.playground.league.shared.domain.PlayerStatus;
import com.wilton.playground.user.service.PlaygroundUserService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Controller-level coverage for the placeholder-player mutations' union branches, including the
 * typed {@code InsufficientGroupRoleException → InsufficientGroupRoleError} mapping.
 */
@GraphQlTest(GroupPlayerController.class)
class GroupPlayerControllerGraphQlTest extends AbstractGraphQlTest {

    private static final Long GROUP_ID = 99L;
    private static final Long PLAYER_ID = 400L;

    @MockitoBean
    private GroupPlayerService groupPlayerService;

    @MockitoBean
    private GroupService groupService;

    @MockitoBean
    private PlaygroundUserService playgroundUserService;

    @MockitoBean
    private ConversionService conversionService;

    private static GroupPlayerGraphQLDto playerDto(PlayerStatus status) {
        GroupPlayerGraphQLDto dto = new GroupPlayerGraphQLDto();
        dto.setId(PLAYER_ID);
        dto.setGroupId(GROUP_ID);
        dto.setDisplayName("Ringer");
        dto.setStatus(status);
        return dto;
    }

    @Test
    void createGroupPlaceholderPlayer_happyPath_returnsPlayer() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(groupPlayerService.createPlaceholderPlayer(any(), any())).thenReturn(new GroupPlayer());
        when(conversionService.convert(any(GroupPlayer.class), eq(GroupPlayerGraphQLDto.class)))
                .thenReturn(playerDto(PlayerStatus.ACTIVE));

        graphQlTester
                .document("""
                        mutation {
                          createGroupPlaceholderPlayer(input: { groupId: "99", displayName: "Ringer" }) {
                            __typename
                            ... on CreateGroupPlaceholderPlayerResponse { player { id displayName status user { id } } }
                          }
                        }
                        """)
                .execute()
                .path("createGroupPlaceholderPlayer.__typename")
                .entity(String.class)
                .isEqualTo("CreateGroupPlaceholderPlayerResponse")
                .path("createGroupPlaceholderPlayer.player.displayName")
                .entity(String.class)
                .isEqualTo("Ringer")
                .path("createGroupPlaceholderPlayer.player.user")
                .valueIsNull();
    }

    @Test
    void createGroupPlaceholderPlayer_nonAdmin_returnsInsufficientGroupRoleError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(groupPlayerService.createPlaceholderPlayer(any(), any()))
                .thenThrow(new InsufficientGroupRoleException(GROUP_ID, "GROUP_ADMIN"));

        graphQlTester
                .document("""
                        mutation {
                          createGroupPlaceholderPlayer(input: { groupId: "99", displayName: "Ringer" }) {
                            __typename
                            ... on InsufficientGroupRoleError { message groupId }
                          }
                        }
                        """)
                .execute()
                .path("createGroupPlaceholderPlayer.__typename")
                .entity(String.class)
                .isEqualTo("InsufficientGroupRoleError")
                .path("createGroupPlaceholderPlayer.groupId")
                .entity(String.class)
                .isEqualTo("99");
    }

    @Test
    void updateGroupPlaceholderPlayer_unknownPlayer_returnsGroupPlayerNotFoundError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(groupPlayerService.updatePlaceholderPlayer(any(), any()))
                .thenThrow(new GroupPlayerNotFoundException(PLAYER_ID));

        graphQlTester
                .document("""
                        mutation {
                          updateGroupPlaceholderPlayer(input: { playerId: "400", displayName: "New" }) {
                            __typename
                            ... on GroupPlayerNotFoundError { message playerId }
                          }
                        }
                        """)
                .execute()
                .path("updateGroupPlaceholderPlayer.__typename")
                .entity(String.class)
                .isEqualTo("GroupPlayerNotFoundError")
                .path("updateGroupPlaceholderPlayer.playerId")
                .entity(String.class)
                .isEqualTo("400");
    }

    @Test
    void deleteGroupPlaceholderPlayer_happyPath_returnsDeletedId() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());

        graphQlTester
                .document("""
                        mutation {
                          deleteGroupPlaceholderPlayer(playerId: "400") {
                            __typename
                            ... on DeleteGroupPlaceholderPlayerResponse { id }
                          }
                        }
                        """)
                .execute()
                .path("deleteGroupPlaceholderPlayer.__typename")
                .entity(String.class)
                .isEqualTo("DeleteGroupPlaceholderPlayerResponse")
                .path("deleteGroupPlaceholderPlayer.id")
                .entity(String.class)
                .isEqualTo("400");
    }

    @Test
    void removeGroupPlayer_happyPath_returnsRemovedPlayer() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(groupPlayerService.removeGroupPlayer(any(), any())).thenReturn(new GroupPlayer());
        when(conversionService.convert(any(GroupPlayer.class), eq(GroupPlayerGraphQLDto.class)))
                .thenReturn(playerDto(PlayerStatus.REMOVED));

        graphQlTester
                .document("""
                        mutation {
                          removeGroupPlayer(input: { playerId: "400" }) {
                            __typename
                            ... on RemoveGroupPlayerResponse { player { id status } }
                          }
                        }
                        """)
                .execute()
                .path("removeGroupPlayer.__typename")
                .entity(String.class)
                .isEqualTo("RemoveGroupPlayerResponse")
                .path("removeGroupPlayer.player.status")
                .entity(String.class)
                .isEqualTo("REMOVED");
    }

    // ============================================================================
    // Archived group: the exception's group id is echoed, never an input id
    // ============================================================================

    @Test
    void createGroupPlaceholderPlayer_groupArchived_returnsGroupArchivedError() {
        authenticate();
        when(groupPlayerService.createPlaceholderPlayer(any(), any())).thenThrow(new GroupArchivedException(GROUP_ID));

        assertGroupArchived(
                "createGroupPlaceholderPlayer(input: { groupId: \"99\", displayName: \"Ringer\" })",
                "createGroupPlaceholderPlayer");
    }

    @Test
    void updateGroupPlaceholderPlayer_groupArchived_returnsGroupArchivedError() {
        authenticate();
        when(groupPlayerService.updatePlaceholderPlayer(any(), any())).thenThrow(new GroupArchivedException(GROUP_ID));

        assertGroupArchived(
                "updateGroupPlaceholderPlayer(input: { playerId: \"400\", displayName: \"New\" })",
                "updateGroupPlaceholderPlayer");
    }

    @Test
    void deleteGroupPlaceholderPlayer_groupArchived_returnsGroupArchivedError() {
        authenticate();
        doThrow(new GroupArchivedException(GROUP_ID))
                .when(groupPlayerService)
                .deletePlaceholderPlayer(eq(PLAYER_ID), any());

        assertGroupArchived("deleteGroupPlaceholderPlayer(playerId: \"400\")", "deleteGroupPlaceholderPlayer");
    }

    @Test
    void removeGroupPlayer_groupArchived_returnsGroupArchivedError() {
        authenticate();
        when(groupPlayerService.removeGroupPlayer(eq(PLAYER_ID), any()))
                .thenThrow(new GroupArchivedException(GROUP_ID));

        assertGroupArchived("removeGroupPlayer(input: { playerId: \"400\" })", "removeGroupPlayer");
    }

    private void authenticate() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
    }

    private void assertGroupArchived(String call, String field) {
        graphQlTester
                .document("mutation { " + call + " { __typename ... on GroupArchivedError { message groupId } } }")
                .execute()
                .path(field + ".__typename")
                .entity(String.class)
                .isEqualTo("GroupArchivedError")
                .path(field + ".groupId")
                .entity(String.class)
                .isEqualTo("99")
                .path(field + ".message")
                .entity(String.class)
                .isEqualTo("Group 99 is archived");
    }
}
