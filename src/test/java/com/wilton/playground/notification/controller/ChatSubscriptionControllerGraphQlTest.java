package com.wilton.playground.notification.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.shared.ChatRoomRole;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.notification.controller.dto.ChatMessageGraphQLDto;
import com.wilton.playground.notification.controller.dto.ChatRoomGraphQLDto;
import com.wilton.playground.notification.controller.dto.ChatRoomMemberGraphQLDto;
import com.wilton.playground.notification.controller.dto.GroupChatRoomGraphQLDto;
import com.wilton.playground.notification.controller.dto.TextChatMessageGraphQLDto;
import com.wilton.playground.notification.controller.dto.event.ChatEventGraphQLDto;
import com.wilton.playground.notification.controller.dto.event.ChatMessageSentEventGraphQLDto;
import com.wilton.playground.notification.controller.dto.event.ChatMessageUpdatedEventGraphQLDto;
import com.wilton.playground.notification.controller.dto.event.ChatRoomMemberAddedEventGraphQLDto;
import com.wilton.playground.notification.controller.dto.event.ChatRoomMemberRemovedEventGraphQLDto;
import com.wilton.playground.notification.domain.GroupChatRoom;
import com.wilton.playground.notification.domain.TextChatMessage;
import com.wilton.playground.notification.service.ChatEventPublisher;
import com.wilton.playground.notification.service.ChatMessageService;
import com.wilton.playground.notification.service.ChatRoomService;
import com.wilton.playground.notification.service.dto.event.ChatMessageEvent;
import com.wilton.playground.notification.service.dto.event.ChatMessageSentEvent;
import com.wilton.playground.notification.service.dto.event.ChatMessageUpdatedEvent;
import com.wilton.playground.notification.service.dto.event.ChatRoomMemberAddedEvent;
import com.wilton.playground.notification.service.dto.event.ChatRoomMemberRemovedEvent;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

@GraphQlTest(ChatSubscriptionController.class)
class ChatSubscriptionControllerGraphQlTest extends AbstractGraphQlTest {
    private static final Long ROOM_ID = 42L;

    @MockitoBean
    private ChatEventPublisher eventPublisher;

    @MockitoBean
    private ChatMessageService chatMessageService;

    @MockitoBean
    private ChatRoomService chatRoomService;

    @MockitoBean
    private ConversionService conversionService;

    @Test
    void chatEvents_streamsEvents() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);

        var chatMessageEvent = mock(ChatMessageEvent.class);

        var eventDto = new ChatMessageSentEventGraphQLDto();
        eventDto.setChatRoomId(42L);
        eventDto.setCreatedDate(Instant.now());

        when(eventPublisher.events(any())).thenReturn(Flux.just(chatMessageEvent));
        when(conversionService.convert(any(ChatMessageEvent.class), eq(ChatEventGraphQLDto.class)))
                .thenReturn(eventDto);

        Flux<ChatMessageSentEventGraphQLDto> result = graphQlTester
                .document("""
                        subscription {
                          chatEvents {
                            __typename
                            ... on ChatMessageSentEvent {
                              createdDate
                            }
                          }
                        }
                        """)
                .executeSubscription()
                .toFlux("chatEvents", ChatMessageSentEventGraphQLDto.class);

        StepVerifier.create(result).expectNextCount(1).verifyComplete();
    }

    @Test
    void chatEvents_streamsMemberRemovedEvent() {
        setAuthentication(TestConstants.principal(1L));

        var removed = new ChatRoomMemberRemovedEvent();
        var removedDto = new ChatRoomMemberRemovedEventGraphQLDto();
        removedDto.setChatRoomId(42L);
        removedDto.setUserId(7L);
        removedDto.setCreatedDate(Instant.now());

        when(eventPublisher.events(any())).thenReturn(Flux.just(removed));
        when(conversionService.convert(removed, ChatEventGraphQLDto.class)).thenReturn(removedDto);

        Flux<GraphQlTester.Response> result =
                graphQlTester.document("""
                        subscription {
                          chatEvents {
                            __typename
                            chatRoomId
                            ... on ChatRoomMemberRemovedEvent { userId }
                          }
                        }
                        """).executeSubscription().toFlux();

        StepVerifier.create(result)
                .assertNext(response -> response.errors()
                        .verify()
                        .path("chatEvents.__typename")
                        .entity(String.class)
                        .isEqualTo("ChatRoomMemberRemovedEvent")
                        .path("chatEvents.chatRoomId")
                        .entity(String.class)
                        .isEqualTo("42")
                        .path("chatEvents.userId")
                        .entity(String.class)
                        .isEqualTo("7"))
                .verifyComplete();
    }

    @Test
    void chatEvents_memberAdded_resolvesTheMemberFromTheEventAndTheRoomForAMember() {
        setAuthentication(TestConstants.principal(1L));
        Instant joined = Instant.parse("2026-12-16T10:00:00Z");
        var added = new ChatRoomMemberAddedEvent();
        var addedDto = new ChatRoomMemberAddedEventGraphQLDto();
        addedDto.setChatRoomId(ROOM_ID);
        addedDto.setCreatedDate(joined);
        addedDto.setMember(new ChatRoomMemberGraphQLDto(30L, 7L, ChatRoomRole.MEMBER, joined));

        when(eventPublisher.events(any())).thenReturn(Flux.just(added));
        when(conversionService.convert(added, ChatEventGraphQLDto.class)).thenReturn(addedDto);
        stubRoom();

        StepVerifier.create(subscribe("""
                        chatRoomId
                        chatRoom { id }
                        ... on ChatRoomMemberAddedEvent { member { id role joinedDate } }
                        """))
                .assertNext(response -> response.errors()
                        .verify()
                        .path("chatEvents.chatRoomId")
                        .entity(String.class)
                        .isEqualTo(ROOM_ID.toString())
                        .path("chatEvents.chatRoom.id")
                        .entity(String.class)
                        .isEqualTo(ROOM_ID.toString())
                        .path("chatEvents.member.id")
                        .entity(String.class)
                        .isEqualTo("30")
                        .path("chatEvents.member.role")
                        .entity(String.class)
                        .isEqualTo("MEMBER")
                        .path("chatEvents.member.joinedDate")
                        .entity(String.class)
                        .isEqualTo("2026-12-16T10:00:00Z"))
                .verifyComplete();
    }

    @Test
    void chatEvents_memberRemoved_roomIsNullForThePersonRemoved() {
        setAuthentication(TestConstants.principal(7L));
        var removed = new ChatRoomMemberRemovedEvent();
        when(eventPublisher.events(any())).thenReturn(Flux.just(removed));
        when(conversionService.convert(removed, ChatEventGraphQLDto.class)).thenReturn(removedDto(7L));
        stubRoom();

        StepVerifier.create(subscribe("""
                        chatRoomId
                        chatRoom { id }
                        ... on ChatRoomMemberRemovedEvent { userId }
                        """))
                .assertNext(response -> response.errors()
                        .verify()
                        .path("chatEvents.chatRoomId")
                        .entity(String.class)
                        .isEqualTo(ROOM_ID.toString())
                        .path("chatEvents.chatRoom")
                        .valueIsNull()
                        .path("chatEvents.userId")
                        .entity(String.class)
                        .isEqualTo("7"))
                .verifyComplete();
        verify(chatRoomService, never()).getChatRooms(eq(Set.of(ROOM_ID)), any(), any());
    }

    @Test
    void chatEvents_memberRemoved_roomIsShownToARemainingMember() {
        setAuthentication(TestConstants.principal(1L));
        var removed = new ChatRoomMemberRemovedEvent();
        when(eventPublisher.events(any())).thenReturn(Flux.just(removed));
        when(conversionService.convert(removed, ChatEventGraphQLDto.class)).thenReturn(removedDto(7L));
        stubRoom();

        StepVerifier.create(subscribe("chatRoom { id }"))
                .assertNext(response -> response.errors()
                        .verify()
                        .path("chatEvents.chatRoom.id")
                        .entity(String.class)
                        .isEqualTo(ROOM_ID.toString()))
                .verifyComplete();
    }

    @Test
    void chatEvents_twoEventsForOneMessage_eachResolvesItsMessage() {
        setAuthentication(TestConstants.principal(1L));
        var sent = new ChatMessageSentEvent();
        var updated = new ChatMessageUpdatedEvent();
        var sentDto = new ChatMessageSentEventGraphQLDto();
        sentDto.setChatRoomId(ROOM_ID);
        sentDto.setChatMessageId(500L);
        sentDto.setCreatedDate(Instant.now());
        var updatedDto = new ChatMessageUpdatedEventGraphQLDto();
        updatedDto.setChatRoomId(ROOM_ID);
        updatedDto.setChatMessageId(500L);
        updatedDto.setCreatedDate(Instant.now());
        var message = new TextChatMessage();
        message.setId(500L);
        var messageDto = new TextChatMessageGraphQLDto();
        messageDto.setId(500L);

        when(eventPublisher.events(any())).thenReturn(Flux.just(sent, updated));
        when(conversionService.convert(sent, ChatEventGraphQLDto.class)).thenReturn(sentDto);
        when(conversionService.convert(updated, ChatEventGraphQLDto.class)).thenReturn(updatedDto);
        when(chatMessageService.getChatMessages(eq(Set.of(500L)), any(), any(), any()))
                .thenReturn(Window.from(List.of(message), ScrollPosition::offset, false));
        when(conversionService.convert(message, ChatMessageGraphQLDto.class)).thenReturn(messageDto);

        StepVerifier.create(subscribe("... on ChatMessageEvent { chatMessage { id } }"))
                .assertNext(response -> response.errors()
                        .verify()
                        .path("chatEvents.chatMessage.id")
                        .entity(String.class)
                        .isEqualTo("500"))
                .assertNext(response -> response.errors()
                        .verify()
                        .path("chatEvents.chatMessage.id")
                        .entity(String.class)
                        .isEqualTo("500"))
                .verifyComplete();
    }

    private Flux<GraphQlTester.Response> subscribe(String selection) {
        return graphQlTester
                .document("subscription { chatEvents { __typename %s } }".formatted(selection))
                .executeSubscription()
                .toFlux();
    }

    private void stubRoom() {
        var room = new GroupChatRoom();
        room.setId(ROOM_ID);
        var roomDto = new GroupChatRoomGraphQLDto();
        roomDto.setId(ROOM_ID);
        when(chatRoomService.getChatRooms(anySet(), any(), any()))
                .thenReturn(Window.from(List.of(), ScrollPosition::offset, false));
        when(chatRoomService.getChatRooms(eq(Set.of(ROOM_ID)), any(), any()))
                .thenReturn(Window.from(List.of(room), ScrollPosition::offset, false));
        when(conversionService.convert(room, ChatRoomGraphQLDto.class)).thenReturn(roomDto);
    }

    private static ChatRoomMemberRemovedEventGraphQLDto removedDto(Long userId) {
        var removedDto = new ChatRoomMemberRemovedEventGraphQLDto();
        removedDto.setChatRoomId(ROOM_ID);
        removedDto.setUserId(userId);
        removedDto.setCreatedDate(Instant.now());
        return removedDto;
    }

    @Test
    void chatEvents_streamsEmptyFlux_whenNoEvents() {
        var principal = TestConstants.principal(2L);
        setAuthentication(principal);

        when(eventPublisher.events(any())).thenReturn(Flux.empty());

        Flux<ChatMessageSentEventGraphQLDto> result = graphQlTester
                .document("""
                        subscription {
                          chatEvents {
                            __typename
                          }
                        }
                        """)
                .executeSubscription()
                .toFlux("chatEvents", ChatMessageSentEventGraphQLDto.class);

        StepVerifier.create(result).verifyComplete();
    }

    @Test
    void chatEvents_streamsMultipleEvents() {
        var principal = TestConstants.principal(3L);
        setAuthentication(principal);

        var chatMessageEvent1 = mock(ChatMessageEvent.class);
        var chatMessageEvent2 = mock(ChatMessageEvent.class);

        var eventDto1 = new ChatMessageSentEventGraphQLDto();
        eventDto1.setChatRoomId(10L);
        eventDto1.setCreatedDate(Instant.now());

        var eventDto2 = new ChatMessageSentEventGraphQLDto();
        eventDto2.setChatRoomId(20L);
        eventDto2.setCreatedDate(Instant.now());

        when(eventPublisher.events(any())).thenReturn(Flux.just(chatMessageEvent1, chatMessageEvent2));
        when(conversionService.convert(eq(chatMessageEvent1), eq(ChatEventGraphQLDto.class)))
                .thenReturn(eventDto1);
        when(conversionService.convert(eq(chatMessageEvent2), eq(ChatEventGraphQLDto.class)))
                .thenReturn(eventDto2);

        Flux<ChatMessageSentEventGraphQLDto> result = graphQlTester
                .document("""
                        subscription {
                          chatEvents {
                            __typename
                          }
                        }
                        """)
                .executeSubscription()
                .toFlux("chatEvents", ChatMessageSentEventGraphQLDto.class);

        StepVerifier.create(result).expectNextCount(2).verifyComplete();
    }
}
