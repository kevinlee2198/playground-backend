package com.wilton.playground.notification.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.notification.controller.dto.ChatMessageGraphQLDto;
import com.wilton.playground.notification.controller.dto.ChatRoomGraphQLDto;
import com.wilton.playground.notification.controller.dto.DirectMessageChatRoomGraphQLDto;
import com.wilton.playground.notification.controller.dto.MediaChatMessageGraphQLDto;
import com.wilton.playground.notification.controller.dto.TextChatMessageGraphQLDto;
import com.wilton.playground.notification.domain.ChatMessage;
import com.wilton.playground.notification.domain.DirectMessageChatRoom;
import com.wilton.playground.notification.domain.MediaChatMessage;
import com.wilton.playground.notification.domain.TextChatMessage;
import com.wilton.playground.notification.exception.MessageNotEditableException;
import com.wilton.playground.notification.repository.ChatRoomMemberRepository;
import com.wilton.playground.notification.service.ChatMessageService;
import com.wilton.playground.notification.service.ChatRoomService;
import com.wilton.playground.notification.service.dto.SendChatMessageRequest;
import com.wilton.playground.notification.service.dto.UpdateChatMessageRequest;
import com.wilton.playground.resource.controller.dto.FileResourceGraphQLDto;
import com.wilton.playground.resource.controller.dto.ResourceGraphQLDto;
import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.ResourceService;
import com.wilton.playground.resource.service.UploadContentMismatchException;
import com.wilton.playground.resource.service.UploadNotArrivedException;
import com.wilton.playground.user.service.FollowService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest({ChatMessageController.class, ChatRoomController.class})
class ChatMessageControllerGraphQlTest extends AbstractGraphQlTest {

    private static final String MEDIA_RESOURCES_QUERY = """
            query {
              chatRoom(id: 1) {
                chatMessages(last: 20) {
                  edges { node { ... on MediaChatMessage { id resource { id } } } }
                }
              }
            }
            """;

    @MockitoBean
    private ChatMessageService chatMessageService;

    @MockitoBean
    private ChatRoomService chatRoomService;

    @MockitoBean
    private ConversionService conversionService;

    @MockitoBean
    private FollowService followService;

    @MockitoBean
    private ChatRoomMemberRepository chatRoomMemberRepository;

    @MockitoBean
    private ResourceService resourceService;

    @Test
    void chatMessages_returnsPaginatedMessages() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);

        DirectMessageChatRoom chatRoom = new DirectMessageChatRoom();
        chatRoom.setId(1L);

        DirectMessageChatRoomGraphQLDto chatRoomDto = new DirectMessageChatRoomGraphQLDto();
        chatRoomDto.setId(1L);

        TextChatMessage message1 = new TextChatMessage();
        message1.setId(101L);

        TextChatMessage message2 = new TextChatMessage();
        message2.setId(102L);

        TextChatMessageGraphQLDto msgDto1 = new TextChatMessageGraphQLDto();
        msgDto1.setId(101L);
        msgDto1.setContent("Hello!");

        TextChatMessageGraphQLDto msgDto2 = new TextChatMessageGraphQLDto();
        msgDto2.setId(102L);
        msgDto2.setContent("World!");

        when(chatRoomService.getChatRoomStrict(eq(1L), any())).thenReturn(chatRoom);
        when(conversionService.convert(eq(chatRoom), eq(ChatRoomGraphQLDto.class)))
                .thenReturn(chatRoomDto);
        when(chatMessageService.getMessages(eq(1L), any(), any()))
                .thenReturn(Window.from(List.of(message1, message2), ScrollPosition::offset, false));
        when(conversionService.convert(eq(message1), eq(ChatMessageGraphQLDto.class)))
                .thenReturn(msgDto1);
        when(conversionService.convert(eq(message2), eq(ChatMessageGraphQLDto.class)))
                .thenReturn(msgDto2);

        graphQlTester
                .document("""
                        query {
                          chatRoom(id: 1) {
                            ... on DirectMessageChatRoom {
                              chatMessages(last: 20) {
                                edges {
                                  cursor
                                  node {
                                    ... on TextChatMessage {
                                      id
                                      content
                                    }
                                  }
                                }
                                pageInfo {
                                  hasNextPage
                                  hasPreviousPage
                                }
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("chatRoom.chatMessages.edges[0].node.id")
                .entity(String.class)
                .isEqualTo("101")
                .path("chatRoom.chatMessages.edges[0].node.content")
                .entity(String.class)
                .isEqualTo("Hello!")
                .path("chatRoom.chatMessages.edges[1].node.id")
                .entity(String.class)
                .isEqualTo("102")
                .path("chatRoom.chatMessages.pageInfo.hasNextPage")
                .entity(Boolean.class)
                .isEqualTo(false);
    }

    @Test
    void sendChatMessage_text_returnsResponse() {
        var principal = TestConstants.principal(2L);
        setAuthentication(principal);

        TextChatMessage chatMessage = new TextChatMessage();
        chatMessage.setId(10L);

        TextChatMessageGraphQLDto msgDto = new TextChatMessageGraphQLDto();
        msgDto.setId(10L);
        msgDto.setContent("Hello!");

        when(conversionService.convert(any(), eq(SendChatMessageRequest.class))).thenReturn(null);
        when(chatMessageService.sendChatMessage(any(), any())).thenReturn(chatMessage);
        when(conversionService.convert(eq(chatMessage), eq(ChatMessageGraphQLDto.class)))
                .thenReturn(msgDto);

        graphQlTester
                .document("""
                        mutation {
                          sendChatMessage(input: { textMessage: { chatRoomId: 1, content: "Hello!" } }) {
                            ... on SendChatMessageResponse {
                              chatMessage {
                                ... on TextChatMessage {
                                  id
                                  content
                                }
                              }
                            }
                            ... on ChatRoomNotFoundError {
                              message
                            }
                          }
                        }
                        """)
                .execute()
                .path("sendChatMessage.chatMessage.id")
                .entity(String.class)
                .isEqualTo("10")
                .path("sendChatMessage.chatMessage.content")
                .entity(String.class)
                .isEqualTo("Hello!");
    }

    @Test
    void sendChatMessage_media_returnsResponse() {
        var principal = TestConstants.principal(3L);
        setAuthentication(principal);

        TextChatMessage chatMessage = new TextChatMessage();
        chatMessage.setId(20L);

        MediaChatMessageGraphQLDto msgDto = new MediaChatMessageGraphQLDto();
        msgDto.setId(20L);
        msgDto.setCaption("A photo");

        when(conversionService.convert(any(), eq(SendChatMessageRequest.class))).thenReturn(null);
        when(chatMessageService.sendChatMessage(any(), any())).thenReturn(chatMessage);
        when(conversionService.convert(eq(chatMessage), eq(ChatMessageGraphQLDto.class)))
                .thenReturn(msgDto);

        graphQlTester
                .document("""
                        mutation {
                          sendChatMessage(input: { mediaMessage: { chatRoomId: 1, resourceId: 99, caption: "A photo" } }) {
                            ... on SendChatMessageResponse {
                              chatMessage {
                                ... on MediaChatMessage {
                                  id
                                  caption
                                }
                              }
                            }
                            ... on ChatRoomNotFoundError {
                              message
                            }
                          }
                        }
                        """)
                .execute()
                .path("sendChatMessage.chatMessage.id")
                .entity(String.class)
                .isEqualTo("20")
                .path("sendChatMessage.chatMessage.caption")
                .entity(String.class)
                .isEqualTo("A photo");
    }

    @Test
    void sendChatMessage_returnsError_chatRoomNotFound() {
        var principal = TestConstants.principal(4L);
        setAuthentication(principal);

        when(conversionService.convert(any(), eq(SendChatMessageRequest.class))).thenReturn(null);
        when(chatMessageService.sendChatMessage(any(), any()))
                .thenThrow(new ResourceNotFoundException("chat-room", "id", 999L));

        graphQlTester
                .document("""
                        mutation {
                          sendChatMessage(input: { textMessage: { chatRoomId: 999, content: "Hello!" } }) {
                            ... on SendChatMessageResponse {
                              chatMessage {
                                ... on TextChatMessage {
                                  id
                                }
                              }
                            }
                            ... on ChatRoomNotFoundError {
                              message
                              chatRoomId
                            }
                          }
                        }
                        """)
                .execute()
                .path("sendChatMessage.chatRoomId")
                .entity(String.class)
                .isEqualTo("999");
    }

    @Test
    void sendChatMessage_resourceMissing_returnsResourceNotFoundError() {
        var principal = TestConstants.principal(4L);
        setAuthentication(principal);

        when(conversionService.convert(any(), eq(SendChatMessageRequest.class))).thenReturn(null);
        when(chatMessageService.sendChatMessage(any(), any()))
                .thenThrow(new ResourceNotFoundException(ResourceService.RESOURCE_NAME, "id", 99L));

        graphQlTester
                .document("""
                        mutation {
                          sendChatMessage(input: { mediaMessage: { chatRoomId: 1, resourceId: 99 } }) {
                            __typename
                            ... on Error {
                              message
                            }
                          }
                        }
                        """)
                .execute()
                .errors()
                .verify()
                .path("sendChatMessage.__typename")
                .entity(String.class)
                .isEqualTo("ResourceNotFoundError");
    }

    @Test
    void sendMedia_ofAnotherFormat_isUploadRejectedError_contentMismatch() {
        assertUploadRejected(
                new UploadContentMismatchException(),
                "CONTENT_MISMATCH",
                "The uploaded file is not an allowed format for this upload.");
    }

    @Test
    void sendMedia_thatNeverArrived_isUploadRejectedError_notUploaded() {
        assertUploadRejected(new UploadNotArrivedException(), "NOT_UPLOADED", "The file has not been uploaded yet.");
    }

    private void assertUploadRejected(RuntimeException thrown, String reason, String message) {
        setAuthentication(TestConstants.principal(4L));

        when(conversionService.convert(any(), eq(SendChatMessageRequest.class))).thenReturn(null);
        when(chatMessageService.sendChatMessage(any(), any())).thenThrow(thrown);

        graphQlTester
                .document("""
                        mutation {
                          sendChatMessage(input: { mediaMessage: { chatRoomId: 1, resourceId: 99 } }) {
                            __typename
                            ... on UploadRejectedError {
                              message
                              reason
                            }
                          }
                        }
                        """)
                .execute()
                .errors()
                .verify()
                .path("sendChatMessage.__typename")
                .entity(String.class)
                .isEqualTo("UploadRejectedError")
                .path("sendChatMessage.reason")
                .entity(String.class)
                .isEqualTo(reason)
                .path("sendChatMessage.message")
                .entity(String.class)
                .isEqualTo(message);
    }

    @Test
    void updateChatMessage_returnsResponse() {
        var principal = TestConstants.principal(5L);
        setAuthentication(principal);

        TextChatMessage chatMessage = new TextChatMessage();
        chatMessage.setId(1L);

        TextChatMessageGraphQLDto msgDto = new TextChatMessageGraphQLDto();
        msgDto.setId(1L);
        msgDto.setContent("Updated content");

        when(conversionService.convert(any(), eq(UpdateChatMessageRequest.class)))
                .thenReturn(null);
        when(chatMessageService.updateChatMessage(any(), any())).thenReturn(chatMessage);
        when(conversionService.convert(eq(chatMessage), eq(ChatMessageGraphQLDto.class)))
                .thenReturn(msgDto);

        graphQlTester
                .document("""
                        mutation {
                          updateChatMessage(input: { textMessage: { id: 1, content: "Updated content" } }) {
                            ... on UpdateChatMessageResponse {
                              chatMessage {
                                ... on TextChatMessage {
                                  id
                                  content
                                }
                              }
                            }
                            ... on MessageNotEditableError {
                              message
                            }
                          }
                        }
                        """)
                .execute()
                .path("updateChatMessage.chatMessage.id")
                .entity(String.class)
                .isEqualTo("1")
                .path("updateChatMessage.chatMessage.content")
                .entity(String.class)
                .isEqualTo("Updated content");
    }

    @Test
    void updateChatMessage_returnsError_messageNotEditable() {
        var principal = TestConstants.principal(6L);
        setAuthentication(principal);

        when(conversionService.convert(any(), eq(UpdateChatMessageRequest.class)))
                .thenReturn(null);
        when(chatMessageService.updateChatMessage(any(), any()))
                .thenThrow(new MessageNotEditableException("Message is no longer editable"));

        graphQlTester
                .document("""
                        mutation {
                          updateChatMessage(input: { textMessage: { id: 1, content: "Too late" } }) {
                            ... on UpdateChatMessageResponse {
                              chatMessage {
                                ... on TextChatMessage {
                                  id
                                }
                              }
                            }
                            ... on MessageNotEditableError {
                              message
                            }
                          }
                        }
                        """)
                .execute()
                .path("updateChatMessage.message")
                .entity(String.class)
                .isEqualTo("Message is no longer editable");
    }

    @Test
    void mediaResource_lookupFails_isAnErrorOnTheField_notAMissingFile() {
        setAuthentication(TestConstants.principal(1L));
        DirectMessageChatRoom chatRoom = new DirectMessageChatRoom();
        chatRoom.setId(1L);
        DirectMessageChatRoomGraphQLDto chatRoomDto = new DirectMessageChatRoomGraphQLDto();
        chatRoomDto.setId(1L);
        MediaChatMessage message = new MediaChatMessage();
        message.setId(201L);
        MediaChatMessageGraphQLDto messageDto = new MediaChatMessageGraphQLDto();
        messageDto.setId(201L);

        when(chatRoomService.getChatRoomStrict(eq(1L), any())).thenReturn(chatRoom);
        when(conversionService.convert(eq(chatRoom), eq(ChatRoomGraphQLDto.class)))
                .thenReturn(chatRoomDto);
        when(chatMessageService.getMessages(eq(1L), any(), any()))
                .thenReturn(Window.from(List.of(message), ScrollPosition::offset, false));
        when(conversionService.convert(eq(message), eq(ChatMessageGraphQLDto.class)))
                .thenReturn(messageDto);
        when(resourceService.getResourcesByOwners(any(), any(), any()))
                .thenThrow(new IllegalStateException("storage unavailable"));

        graphQlTester
                .document("""
                        query {
                          chatRoom(id: 1) {
                            chatMessages(last: 20) {
                              edges { node { ... on MediaChatMessage { id resource { id } } } }
                            }
                          }
                        }
                        """)
                .execute()
                .errors()
                .expect(error -> "chatRoom.chatMessages.edges[0].node.resource".equals(error.getPath())
                        && "INTERNAL_ERROR".equals(String.valueOf(error.getErrorType())))
                .verify()
                .path("chatRoom.chatMessages.edges[0].node.id")
                .entity(String.class)
                .isEqualTo("201")
                .path("chatRoom.chatMessages.edges[0].node.resource")
                .valueIsNull();
    }

    @Test
    void mediaResource_messageDeletedOrGoneSinceItWasRead_isNullWithoutAnError() {
        stubRoomWithMediaMessages(202L, 205L);
        when(resourceService.getResourcesByOwners(eq(UploadPurpose.CHAT_MEDIA), any(), any()))
                .thenReturn(Window.from(List.of(), ScrollPosition::offset, false));

        graphQlTester
                .document(MEDIA_RESOURCES_QUERY)
                .execute()
                .errors()
                .verify()
                .path("chatRoom.chatMessages.edges[0].node.resource")
                .valueIsNull()
                .path("chatRoom.chatMessages.edges[1].node.resource")
                .valueIsNull();

        verify(chatMessageService).getLiveMediaMessageIds(Set.of(202L, 205L));
    }

    @Test
    void mediaResource_missingForAMessageThatIsStillLive_isAnErrorOnTheField_andOnlyTheMissesAreLookedUp() {
        stubRoomWithMediaMessages(201L, 203L);
        ResourceMetadata file = new ResourceMetadata();
        file.setId(7L);
        file.setOwnerEntityId(201L);
        FileResourceGraphQLDto fileDto = new FileResourceGraphQLDto();
        fileDto.setId(7L);
        when(resourceService.getResourcesByOwners(eq(UploadPurpose.CHAT_MEDIA), any(), any()))
                .thenReturn(Window.from(List.of(file), ScrollPosition::offset, false));
        when(conversionService.convert(eq(file), eq(ResourceGraphQLDto.class))).thenReturn(fileDto);
        when(chatMessageService.getLiveMediaMessageIds(Set.of(203L))).thenReturn(Set.of(203L));

        graphQlTester
                .document(MEDIA_RESOURCES_QUERY)
                .execute()
                .errors()
                .expect(error -> "chatRoom.chatMessages.edges[1].node.resource".equals(error.getPath())
                        && "INTERNAL_ERROR".equals(String.valueOf(error.getErrorType())))
                .verify()
                .path("chatRoom.chatMessages.edges[0].node.resource.id")
                .entity(String.class)
                .isEqualTo("7")
                .path("chatRoom.chatMessages.edges[1].node.id")
                .entity(String.class)
                .isEqualTo("203")
                .path("chatRoom.chatMessages.edges[1].node.resource")
                .valueIsNull();

        verify(chatMessageService).getLiveMediaMessageIds(Set.of(203L));
    }

    @Test
    void mediaResource_everyMessageDeleted_looksUpNoFile() {
        List<MediaChatMessageGraphQLDto> messageDtos = stubRoomWithMediaMessages(204L);
        messageDtos.getFirst().setDeletedDate(Instant.parse("2026-01-01T00:00:00Z"));

        graphQlTester
                .document(MEDIA_RESOURCES_QUERY)
                .execute()
                .errors()
                .verify()
                .path("chatRoom.chatMessages.edges[0].node.resource")
                .valueIsNull();

        verify(resourceService, never()).getResourcesByOwners(any(), any(), any());
        verify(chatMessageService, never()).getLiveMediaMessageIds(any());
    }

    private List<MediaChatMessageGraphQLDto> stubRoomWithMediaMessages(Long... messageIds) {
        setAuthentication(TestConstants.principal(1L));
        DirectMessageChatRoom chatRoom = new DirectMessageChatRoom();
        chatRoom.setId(1L);
        DirectMessageChatRoomGraphQLDto chatRoomDto = new DirectMessageChatRoomGraphQLDto();
        chatRoomDto.setId(1L);
        when(chatRoomService.getChatRoomStrict(eq(1L), any())).thenReturn(chatRoom);
        when(conversionService.convert(eq(chatRoom), eq(ChatRoomGraphQLDto.class)))
                .thenReturn(chatRoomDto);

        List<ChatMessage> messages = new ArrayList<>();
        List<MediaChatMessageGraphQLDto> messageDtos = new ArrayList<>();
        for (Long messageId : messageIds) {
            MediaChatMessage message = new MediaChatMessage();
            message.setId(messageId);
            MediaChatMessageGraphQLDto messageDto = new MediaChatMessageGraphQLDto();
            messageDto.setId(messageId);
            when(conversionService.convert(eq(message), eq(ChatMessageGraphQLDto.class)))
                    .thenReturn(messageDto);
            messages.add(message);
            messageDtos.add(messageDto);
        }
        when(chatMessageService.getMessages(eq(1L), any(), any()))
                .thenReturn(Window.from(messages, ScrollPosition::offset, false));
        return messageDtos;
    }

    @Test
    void deleteChatMessage_returnsResponse() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);

        when(chatMessageService.deleteMessage(eq(5L), any())).thenReturn(Optional.empty());

        graphQlTester
                .document("""
                        mutation {
                          deleteChatMessage(input: { id: 5 }) {
                            ... on DeleteChatMessageResponse {
                              id
                            }
                            ... on ChatMessageNotFoundError {
                              message
                            }
                          }
                        }
                        """)
                .execute()
                .path("deleteChatMessage.id")
                .entity(String.class)
                .isEqualTo("5");
    }
}
