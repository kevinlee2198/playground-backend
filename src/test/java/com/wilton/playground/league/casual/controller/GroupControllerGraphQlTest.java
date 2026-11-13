package com.wilton.playground.league.casual.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.league.casual.controller.dto.GroupGraphQLDto;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.domain.GroupStatus;
import com.wilton.playground.league.casual.domain.GroupVisibility;
import com.wilton.playground.league.casual.service.GroupMembershipService;
import com.wilton.playground.league.casual.service.GroupService;
import com.wilton.playground.league.competition.controller.dto.GameSort;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.SlugUnavailableException;
import com.wilton.playground.league.exception.StaleWriteException;
import com.wilton.playground.notification.service.ChatRoomService;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Controller-level coverage for the Group query's member-only null contract and the
 * createGroup/updateGroup/archiveGroup union error branches.
 */
@GraphQlTest(GroupController.class)
class GroupControllerGraphQlTest extends AbstractGraphQlTest {

    private static final Long GROUP_ID = 99L;

    @MockitoBean
    private GroupService groupService;

    @MockitoBean
    private GroupMembershipService groupMembershipService;

    @MockitoBean
    private ChatRoomService chatRoomService;

    @MockitoBean
    private PlaygroundUserService playgroundUserService;

    @MockitoBean
    private ConversionService conversionService;

    @MockitoBean
    private GameGraphQLDtoFactory gameGraphQLDtoFactory;

    private static GroupGraphQLDto groupDto() {
        GroupGraphQLDto dto = new GroupGraphQLDto();
        dto.setId(GROUP_ID);
        dto.setSlug("my-group");
        dto.setName("My Group");
        dto.setVisibility(GroupVisibility.UNLISTED);
        dto.setStatus(GroupStatus.ACTIVE);
        dto.setTimezone("America/New_York");
        return dto;
    }

    @Test
    void group_nonMemberOrUnknown_returnsNull() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(groupService.resolveByIdOrSlug(eq("99"), any())).thenReturn(Optional.empty());

        graphQlTester.document("""
                        query {
                          group(idOrSlug: "99") { id name }
                        }
                        """).execute().path("group").valueIsNull();
    }

    @Test
    void createGroup_happyPath_returnsGroup() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(groupService.createGroup(any(), any())).thenReturn(new Group());
        when(conversionService.convert(any(Group.class), eq(GroupGraphQLDto.class)))
                .thenReturn(groupDto());

        graphQlTester
                .document("""
                        mutation {
                          createGroup(input: { name: "My Group", timezone: "America/New_York" }) {
                            __typename
                            ... on CreateGroupResponse { group { id slug name status } }
                          }
                        }
                        """)
                .execute()
                .path("createGroup.__typename")
                .entity(String.class)
                .isEqualTo("CreateGroupResponse")
                .path("createGroup.group.slug")
                .entity(String.class)
                .isEqualTo("my-group")
                .path("createGroup.group.status")
                .entity(String.class)
                .isEqualTo("ACTIVE");
    }

    @Test
    void createGroup_slugCollision_returnsSlugUnavailableError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(groupService.createGroup(any(), any())).thenThrow(new SlugUnavailableException("my-group", "groups"));

        graphQlTester
                .document("""
                        mutation {
                          createGroup(input: { name: "My Group", timezone: "America/New_York" }) {
                            __typename
                            ... on SlugUnavailableError { message slug }
                          }
                        }
                        """)
                .execute()
                .path("createGroup.__typename")
                .entity(String.class)
                .isEqualTo("SlugUnavailableError")
                .path("createGroup.slug")
                .entity(String.class)
                .isEqualTo("my-group");
    }

    @Test
    void updateGroup_staleVersion_returnsStaleWriteError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(groupService.updateGroup(any(), any())).thenThrow(new StaleWriteException("Group", GROUP_ID));

        graphQlTester
                .document("""
                        mutation {
                          updateGroup(input: { groupId: "99", name: "New", expectedVersion: 1 }) {
                            __typename
                            ... on StaleWriteError { message entityName entityId }
                          }
                        }
                        """)
                .execute()
                .path("updateGroup.__typename")
                .entity(String.class)
                .isEqualTo("StaleWriteError")
                .path("updateGroup.entityName")
                .entity(String.class)
                .isEqualTo("Group");
    }

    @Test
    void updateGroup_archived_returnsGroupArchivedError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(groupService.updateGroup(any(), any())).thenThrow(new GroupArchivedException(GROUP_ID));

        graphQlTester
                .document("""
                        mutation {
                          updateGroup(input: { groupId: "99", name: "New" }) {
                            __typename
                            ... on GroupArchivedError { message groupId }
                          }
                        }
                        """)
                .execute()
                .path("updateGroup.__typename")
                .entity(String.class)
                .isEqualTo("GroupArchivedError")
                .path("updateGroup.groupId")
                .entity(String.class)
                .isEqualTo("99")
                .path("updateGroup.message")
                .entity(String.class)
                .isEqualTo("Group 99 is archived");
    }

    @Test
    void archiveGroup_nonAdmin_returnsInsufficientGroupRoleError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(groupService.archiveGroup(any(), any())).thenThrow(new AccessDeniedException("not a group admin"));

        graphQlTester
                .document("""
                        mutation {
                          archiveGroup(groupId: "99") {
                            __typename
                            ... on InsufficientGroupRoleError { message groupId }
                          }
                        }
                        """)
                .execute()
                .path("archiveGroup.__typename")
                .entity(String.class)
                .isEqualTo("InsufficientGroupRoleError")
                .path("archiveGroup.groupId")
                .entity(String.class)
                .isEqualTo("99");
    }

    @Test
    void groupGames_returnsFactoryBuiltGames_inRequestedSort() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(groupService.resolveByIdOrSlug(eq("99"), any())).thenReturn(Optional.of(new Group()));
        when(conversionService.convert(any(Group.class), eq(GroupGraphQLDto.class)))
                .thenReturn(groupDto());
        Game game = new Game();
        game.setId(900L);
        GameGraphQLDto gameDto = new GameGraphQLDto();
        gameDto.setId(900L);
        gameDto.setParticipationType(ParticipationType.TEAM);
        ArgumentCaptor<Scrollable> scrollable = ArgumentCaptor.forClass(Scrollable.class);
        when(groupService.findGamesForGroup(eq(GROUP_ID), eq(GameStatus.SCHEDULED), scrollable.capture(), any()))
                .thenReturn(Window.from(List.of(game), ScrollPosition::offset, false));
        when(gameGraphQLDtoFactory.createMap(List.of(game))).thenReturn(Map.of(900L, gameDto));

        graphQlTester
                .document("""
                        query {
                          group(idOrSlug: "99") {
                            games(status: SCHEDULED, sort: SCHEDULED_AT_DESC, first: 5) {
                              edges { node { id } }
                            }
                          }
                        }
                        """)
                .execute()
                .path("group.games.edges[0].node.id")
                .entity(String.class)
                .isEqualTo("900");
        assertThat(scrollable.getValue().sort()).isEqualTo(GameSort.toSort(GameSort.SCHEDULED_AT_DESC));
    }
}
