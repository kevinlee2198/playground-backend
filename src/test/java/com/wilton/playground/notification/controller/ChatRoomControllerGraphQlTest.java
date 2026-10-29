package com.wilton.playground.notification.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.shared.ChatRoomRole;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.notification.controller.dto.ChatRoomGraphQLDto;
import com.wilton.playground.notification.controller.dto.ChatRoomMemberGraphQLDto;
import com.wilton.playground.notification.controller.dto.CreateDirectMessageResponseGraphQLDto;
import com.wilton.playground.notification.controller.dto.DirectMessageChatRoomGraphQLDto;
import com.wilton.playground.notification.controller.dto.GroupChatRoomGraphQLDto;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.domain.DirectMessageChatRoom;
import com.wilton.playground.notification.domain.GroupChatRoom;
import com.wilton.playground.notification.exception.ManagedChatRoomException;
import com.wilton.playground.notification.repository.ChatRoomMemberRepository;
import com.wilton.playground.notification.service.ChatRoomService;
import com.wilton.playground.notification.service.dto.ChatRoomCapabilities;
import com.wilton.playground.notification.service.dto.UpdateChatRoomMemberRoleResult;
import com.wilton.playground.user.service.FollowService;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest(ChatRoomController.class)
class ChatRoomControllerGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private ChatRoomService chatRoomService;

    @MockitoBean
    private ConversionService conversionService;

    @MockitoBean
    private FollowService followService;

    @MockitoBean
    private ChatRoomMemberRepository chatRoomMemberRepository;

    // =========================================================================
    // Query: chatRoom
    // =========================================================================

    @Test
    void chatRoom_returnsChatRoom() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);

        DirectMessageChatRoom chatRoom = new DirectMessageChatRoom();
        chatRoom.setId(1L);

        DirectMessageChatRoomGraphQLDto dto = new DirectMessageChatRoomGraphQLDto();
        dto.setId(1L);

        when(chatRoomService.getChatRoomStrict(eq(1L), any())).thenReturn(chatRoom);
        when(conversionService.convert(
                        any(ChatRoom.class),
                        eq(com.wilton.playground.notification.controller.dto.ChatRoomGraphQLDto.class)))
                .thenReturn(dto);

        graphQlTester
                .document("""
                        query {
                          chatRoom(id: 1) {
                            ... on DirectMessageChatRoom {
                              id
                            }
                          }
                        }
                        """)
                .execute()
                .path("chatRoom.id")
                .entity(String.class)
                .isEqualTo("1");
    }

    // =========================================================================
    // ChatRoom.viewerCan / DirectMessageChatRoom.canMessage
    // =========================================================================

    @Test
    void chatRoom_viewerCan_mapsServiceCapabilities() {
        setAuthentication(TestConstants.principal(1L));
        GroupChatRoom chatRoom = new GroupChatRoom();
        chatRoom.setId(3L);
        GroupChatRoomGraphQLDto dto = new GroupChatRoomGraphQLDto();
        dto.setId(3L);
        when(chatRoomService.getChatRoomStrict(eq(3L), any())).thenReturn(chatRoom);
        when(conversionService.convert(any(ChatRoom.class), eq(ChatRoomGraphQLDto.class)))
                .thenReturn(dto);
        when(chatRoomService.capabilitiesFor(any(), any()))
                .thenReturn(Map.of(3L, new ChatRoomCapabilities(true, true, false, true, false, true)));

        graphQlTester
                .document("""
                        query {
                          chatRoom(id: 3) {
                            viewerCan { sendMessage addMember removeMember rename leave updateMemberRole }
                          }
                        }
                        """)
                .execute()
                .path("chatRoom.viewerCan.sendMessage")
                .entity(Boolean.class)
                .isEqualTo(true)
                .path("chatRoom.viewerCan.addMember")
                .entity(Boolean.class)
                .isEqualTo(true)
                .path("chatRoom.viewerCan.removeMember")
                .entity(Boolean.class)
                .isEqualTo(false)
                .path("chatRoom.viewerCan.rename")
                .entity(Boolean.class)
                .isEqualTo(true)
                .path("chatRoom.viewerCan.leave")
                .entity(Boolean.class)
                .isEqualTo(false)
                .path("chatRoom.viewerCan.updateMemberRole")
                .entity(Boolean.class)
                .isEqualTo(true);
    }

    @Test
    void directMessage_canMessage_delegatesToSendMessageCapability() {
        setAuthentication(TestConstants.principal(1L));
        DirectMessageChatRoom chatRoom = new DirectMessageChatRoom();
        chatRoom.setId(4L);
        DirectMessageChatRoomGraphQLDto dto = new DirectMessageChatRoomGraphQLDto();
        dto.setId(4L);
        when(chatRoomService.getChatRoomStrict(eq(4L), any())).thenReturn(chatRoom);
        when(conversionService.convert(any(ChatRoom.class), eq(ChatRoomGraphQLDto.class)))
                .thenReturn(dto);
        when(chatRoomService.capabilitiesFor(any(), any()))
                .thenReturn(Map.of(4L, new ChatRoomCapabilities(true, false, false, false, false, false)));

        graphQlTester
                .document("""
                        query {
                          chatRoom(id: 4) {
                            ... on DirectMessageChatRoom { canMessage }
                          }
                        }
                        """)
                .execute()
                .path("chatRoom.canMessage")
                .entity(Boolean.class)
                .isEqualTo(true);
    }

    // =========================================================================
    // Query: directMessageChatRoom
    // =========================================================================

    @Test
    void directMessageChatRoom_returnsChatRoom() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);

        DirectMessageChatRoom chatRoom = new DirectMessageChatRoom();
        chatRoom.setId(5L);

        DirectMessageChatRoomGraphQLDto dto = new DirectMessageChatRoomGraphQLDto();
        dto.setId(5L);

        when(chatRoomService.getDirectMessageChatRoom(eq(2L), any())).thenReturn(Optional.of(chatRoom));
        when(conversionService.convert(
                        eq(chatRoom), eq(com.wilton.playground.notification.controller.dto.ChatRoomGraphQLDto.class)))
                .thenReturn(dto);

        graphQlTester
                .document("""
                        query {
                          directMessageChatRoom(userId: 2) {
                            ... on DirectMessageChatRoom {
                              id
                            }
                          }
                        }
                        """)
                .execute()
                .path("directMessageChatRoom.id")
                .entity(String.class)
                .isEqualTo("5");
    }

    // =========================================================================
    // Query: chatRooms
    // =========================================================================

    @Test
    void chatRooms_returnsPaginatedResults() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);

        GroupChatRoom room1 = new GroupChatRoom();
        room1.setId(10L);

        GroupChatRoom room2 = new GroupChatRoom();
        room2.setId(20L);

        GroupChatRoomGraphQLDto dto1 = new GroupChatRoomGraphQLDto();
        dto1.setId(10L);
        dto1.setName("Room One");

        GroupChatRoomGraphQLDto dto2 = new GroupChatRoomGraphQLDto();
        dto2.setId(20L);
        dto2.setName("Room Two");

        Window<ChatRoom> chatRoomWindow = Window.from(List.of(room1, room2), ScrollPosition::offset, false);

        when(chatRoomService.getChatRooms(any(com.wilton.playground.common.domain.Scrollable.class), any(), any()))
                .thenReturn(chatRoomWindow);
        when(conversionService.convert(
                        eq(room1), eq(com.wilton.playground.notification.controller.dto.ChatRoomGraphQLDto.class)))
                .thenReturn(dto1);
        when(conversionService.convert(
                        eq(room2), eq(com.wilton.playground.notification.controller.dto.ChatRoomGraphQLDto.class)))
                .thenReturn(dto2);

        graphQlTester
                .document("""
                        query {
                          chatRooms(first: 10) {
                            edges {
                              node {
                                ... on GroupChatRoom {
                                  id
                                  name
                                }
                              }
                            }
                            pageInfo {
                              hasNextPage
                            }
                          }
                        }
                        """)
                .execute()
                .path("chatRooms.edges[0].node.id")
                .entity(String.class)
                .isEqualTo("10")
                .path("chatRooms.edges[0].node.name")
                .entity(String.class)
                .isEqualTo("Room One")
                .path("chatRooms.edges[1].node.id")
                .entity(String.class)
                .isEqualTo("20")
                .path("chatRooms.pageInfo.hasNextPage")
                .entity(Boolean.class)
                .isEqualTo(false);
    }

    // =========================================================================
    // Mutation: createDirectMessage
    // =========================================================================

    @Test
    void createDirectMessage_returnsResponse() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);

        DirectMessageChatRoom chatRoom = new DirectMessageChatRoom();
        chatRoom.setId(100L);

        DirectMessageChatRoomGraphQLDto chatRoomDto = new DirectMessageChatRoomGraphQLDto();
        chatRoomDto.setId(100L);

        CreateDirectMessageResponseGraphQLDto response = new CreateDirectMessageResponseGraphQLDto(chatRoomDto);

        when(conversionService.convert(
                        any(), eq(com.wilton.playground.notification.service.dto.CreateDirectMessageRequest.class)))
                .thenReturn(null);
        when(chatRoomService.createDirectMessage(any(), any())).thenReturn(chatRoom);
        when(conversionService.convert(
                        eq(chatRoom), eq(com.wilton.playground.notification.controller.dto.ChatRoomGraphQLDto.class)))
                .thenReturn(chatRoomDto);

        graphQlTester
                .document("""
                        mutation {
                          createDirectMessage(input: { userId: 2 }) {
                            ... on CreateDirectMessageResponse {
                              chatRoom {
                                ... on DirectMessageChatRoom {
                                  id
                                }
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("createDirectMessage.chatRoom.id")
                .entity(String.class)
                .isEqualTo("100");
    }

    // =========================================================================
    // Mutation: createGroupChat
    // =========================================================================

    @Test
    void createGroupChat_returnsResponse() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);

        GroupChatRoom chatRoom = new GroupChatRoom();
        chatRoom.setId(200L);
        chatRoom.setName("Test Group");

        GroupChatRoomGraphQLDto chatRoomDto = new GroupChatRoomGraphQLDto();
        chatRoomDto.setId(200L);
        chatRoomDto.setName("Test Group");

        when(conversionService.convert(
                        any(), eq(com.wilton.playground.notification.service.dto.CreateGroupChatRequest.class)))
                .thenReturn(null);
        when(chatRoomService.createGroupChat(any(), any())).thenReturn(chatRoom);
        when(conversionService.convert(
                        eq(chatRoom), eq(com.wilton.playground.notification.controller.dto.ChatRoomGraphQLDto.class)))
                .thenReturn(chatRoomDto);

        graphQlTester
                .document("""
                        mutation {
                          createGroupChat(input: { name: "Test Group", userIds: [2, 3] }) {
                            ... on CreateGroupChatResponse {
                              chatRoom {
                                ... on GroupChatRoom {
                                  id
                                  name
                                }
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("createGroupChat.chatRoom.id")
                .entity(String.class)
                .isEqualTo("200")
                .path("createGroupChat.chatRoom.name")
                .entity(String.class)
                .isEqualTo("Test Group");
    }

    // =========================================================================
    // Mutation: addChatRoomMember
    // =========================================================================

    @Test
    void addChatRoomMember_returnsResponse() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);

        ChatRoomMember member = new ChatRoomMember();
        member.setId(300L);

        ChatRoomMemberGraphQLDto memberDto = new ChatRoomMemberGraphQLDto(300L, 2L, null, null);

        when(chatRoomService.addChatRoomMember(eq(1L), eq(2L), any())).thenReturn(member);
        when(conversionService.convert(eq(member), eq(ChatRoomMemberGraphQLDto.class)))
                .thenReturn(memberDto);

        graphQlTester
                .document("""
                        mutation {
                          addChatRoomMember(input: { chatRoomId: 1, userId: 2 }) {
                            ... on AddChatRoomMemberResponse {
                              member {
                                id
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("addChatRoomMember.member.id")
                .entity(String.class)
                .isEqualTo("300");
    }

    // =========================================================================
    // Mutation: removeChatRoomMember
    // =========================================================================

    @Test
    void removeChatRoomMember_returnsResponse() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);

        ChatRoomMember member = new ChatRoomMember();
        member.setId(400L);

        when(chatRoomService.removeChatRoomMember(eq(1L), eq(2L), any())).thenReturn(Optional.of(member));

        graphQlTester
                .document("""
                        mutation {
                          removeChatRoomMember(input: { chatRoomId: 1, userId: 2 }) {
                            ... on RemoveChatRoomMemberResponse {
                              chatRoomId
                              userId
                            }
                          }
                        }
                        """)
                .execute()
                .path("removeChatRoomMember.chatRoomId")
                .entity(String.class)
                .isEqualTo("1")
                .path("removeChatRoomMember.userId")
                .entity(String.class)
                .isEqualTo("2");
    }

    @Test
    void removeChatRoomMember_returnsError_cannotRemoveOwner() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);

        when(chatRoomService.removeChatRoomMember(eq(1L), any(Long.class), any()))
                .thenThrow(new IllegalArgumentException("Cannot remove the owner of the chat room"));

        graphQlTester
                .document("""
                        mutation {
                          removeChatRoomMember(input: { chatRoomId: 1, userId: 10 }) {
                            ... on CannotRemoveOwnerError {
                              message
                            }
                          }
                        }
                        """)
                .execute()
                .path("removeChatRoomMember.message")
                .entity(String.class)
                .isEqualTo("Cannot remove the owner of the chat room");
    }

    // =========================================================================
    // Mutation: renameChatRoom
    // =========================================================================

    @Test
    void renameChatRoom_returnsResponse() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);

        GroupChatRoom chatRoom = new GroupChatRoom();
        chatRoom.setId(1L);
        chatRoom.setName("New Name");

        GroupChatRoomGraphQLDto chatRoomDto = new GroupChatRoomGraphQLDto();
        chatRoomDto.setId(1L);
        chatRoomDto.setName("New Name");

        when(chatRoomService.renameChatRoom(eq(1L), eq("New Name"), any())).thenReturn(chatRoom);
        when(conversionService.convert(
                        eq(chatRoom), eq(com.wilton.playground.notification.controller.dto.ChatRoomGraphQLDto.class)))
                .thenReturn(chatRoomDto);

        graphQlTester
                .document("""
                        mutation {
                          renameChatRoom(input: { chatRoomId: 1, name: "New Name" }) {
                            ... on RenameChatRoomResponse {
                              chatRoom {
                                ... on GroupChatRoom {
                                  name
                                }
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("renameChatRoom.chatRoom.name")
                .entity(String.class)
                .isEqualTo("New Name");
    }

    // =========================================================================
    // Mutation: leaveChatRoom
    // =========================================================================

    @Test
    void leaveChatRoom_returnsResponse() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);

        graphQlTester
                .document("""
                        mutation {
                          leaveChatRoom(input: { chatRoomId: 1 }) {
                            ... on LeaveChatRoomResponse {
                              chatRoomId
                            }
                          }
                        }
                        """)
                .execute()
                .path("leaveChatRoom.chatRoomId")
                .entity(String.class)
                .isEqualTo("1");
    }

    // =========================================================================
    // Mutation: updateChatRoomMemberRole
    // =========================================================================

    @Test
    void updateChatRoomMemberRole_returnsResponse() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);

        ChatRoomMember member = new ChatRoomMember();
        member.setId(500L);

        ChatRoomMemberGraphQLDto memberDto = new ChatRoomMemberGraphQLDto(500L, 2L, null, null);

        UpdateChatRoomMemberRoleResult result = new UpdateChatRoomMemberRoleResult(member, null);

        when(chatRoomService.updateChatRoomMemberRole(eq(1L), eq(2L), eq(ChatRoomRole.ADMIN), any()))
                .thenReturn(result);
        when(conversionService.convert(eq(member), eq(ChatRoomMemberGraphQLDto.class)))
                .thenReturn(memberDto);

        graphQlTester
                .document("""
                        mutation {
                          updateChatRoomMemberRole(input: { chatRoomId: 1, userId: 2, role: ADMIN }) {
                            ... on UpdateChatRoomMemberRoleResponse {
                              member {
                                id
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("updateChatRoomMemberRole.member.id")
                .entity(String.class)
                .isEqualTo("500");
    }

    // =========================================================================
    // Managed (league / casual group) rooms: ManagedChatRoomError
    // =========================================================================

    @Test
    void addChatRoomMember_returnsManagedChatRoomError() {
        setAuthentication(TestConstants.principal(1L));
        when(chatRoomService.addChatRoomMember(eq(1L), eq(2L), any()))
                .thenThrow(new ManagedChatRoomException("managed"));

        expectManagedChatRoomError(
                "addChatRoomMember", "addChatRoomMember(input: { chatRoomId: 1, userId: 2 }) { __typename }");
    }

    @Test
    void removeChatRoomMember_returnsManagedChatRoomError() {
        setAuthentication(TestConstants.principal(1L));
        when(chatRoomService.removeChatRoomMember(eq(1L), eq(2L), any()))
                .thenThrow(new ManagedChatRoomException("managed"));

        expectManagedChatRoomError(
                "removeChatRoomMember", "removeChatRoomMember(input: { chatRoomId: 1, userId: 2 }) { __typename }");
    }

    @Test
    void renameChatRoom_returnsManagedChatRoomError() {
        setAuthentication(TestConstants.principal(1L));
        when(chatRoomService.renameChatRoom(eq(1L), eq("New Name"), any()))
                .thenThrow(new ManagedChatRoomException("managed"));

        expectManagedChatRoomError(
                "renameChatRoom", "renameChatRoom(input: { chatRoomId: 1, name: \"New Name\" }) { __typename }");
    }

    @Test
    void updateChatRoomMemberRole_returnsManagedChatRoomError() {
        setAuthentication(TestConstants.principal(1L));
        when(chatRoomService.updateChatRoomMemberRole(eq(1L), eq(2L), eq(ChatRoomRole.ADMIN), any()))
                .thenThrow(new ManagedChatRoomException("managed"));

        expectManagedChatRoomError(
                "updateChatRoomMemberRole",
                "updateChatRoomMemberRole(input: { chatRoomId: 1, userId: 2, role: ADMIN }) { __typename }");
    }

    @Test
    void leaveChatRoom_returnsManagedChatRoomError() {
        setAuthentication(TestConstants.principal(1L));
        doThrow(new ManagedChatRoomException("managed")).when(chatRoomService).leaveChatRoom(eq(1L), any());

        expectManagedChatRoomError("leaveChatRoom", "leaveChatRoom(input: { chatRoomId: 1 }) { __typename }");
    }

    private void expectManagedChatRoomError(String field, String selection) {
        graphQlTester
                .document("mutation { " + selection + " }")
                .execute()
                .path(field + ".__typename")
                .entity(String.class)
                .isEqualTo("ManagedChatRoomError");
    }
}
