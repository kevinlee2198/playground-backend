package com.wilton.playground.notification.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.shared.ChatRoomRole;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.notification.controller.dto.ChatMessageGraphQLDto;
import com.wilton.playground.notification.controller.dto.ChatRoomGraphQLDto;
import com.wilton.playground.notification.controller.dto.ChatRoomMemberGraphQLDto;
import com.wilton.playground.notification.controller.dto.GroupChatRoomGraphQLDto;
import com.wilton.playground.notification.controller.dto.TextChatMessageGraphQLDto;
import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.domain.GroupChatRoom;
import com.wilton.playground.notification.domain.TextChatMessage;
import com.wilton.playground.notification.service.ChatEventPublisher;
import com.wilton.playground.notification.service.ChatMessageService;
import com.wilton.playground.notification.service.ChatRoomService;
import com.wilton.playground.notification.service.dto.event.ChatMessageSentEvent;
import com.wilton.playground.notification.service.dto.event.ChatMessageUpdatedEvent;
import com.wilton.playground.notification.service.dto.event.ChatRoomMemberAddedEvent;
import com.wilton.playground.notification.service.dto.event.ChatRoomMemberRemovedEvent;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

@GraphQlTest(ChatSubscriptionController.class)
class ChatSubscriptionControllerGraphQlTest extends AbstractGraphQlTest {
    private static final Long ROOM_ID = 42L;

    @Autowired
    private ChatSubscriptionController chatSubscriptionController;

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

        when(eventPublisher.events(any()))
                .thenReturn(Flux.just(new ChatMessageSentEvent(ROOM_ID, 500L, Instant.now())));

        Flux<ChatMessageSentEvent> result =
                graphQlTester.document("""
                        subscription {
                          chatEvents {
                            __typename
                            ... on ChatMessageSentEvent {
                              createdDate
                            }
                          }
                        }
                        """).executeSubscription().toFlux("chatEvents", ChatMessageSentEvent.class);

        StepVerifier.create(result).expectNextCount(1).verifyComplete();
    }

    @Test
    void chatEvents_memberAdded_resolvesTheMemberFromTheEventAndTheRoomForAMember() {
        setAuthentication(TestConstants.principal(1L));
        Instant joined = Instant.parse("2026-12-16T10:00:00Z");
        var member = new ChatRoomMember();

        when(eventPublisher.events(any())).thenReturn(Flux.just(new ChatRoomMemberAddedEvent(ROOM_ID, member, joined)));
        when(conversionService.convert(member, ChatRoomMemberGraphQLDto.class))
                .thenReturn(new ChatRoomMemberGraphQLDto(30L, 7L, ChatRoomRole.MEMBER, joined));
        stubRoomForMember(1L);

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
    void chatEvents_viewerNotInTheRoom_everyEventCarriesNoRoom_andTheStreamGoesOn() {
        setAuthentication(TestConstants.principal(7L));
        var added = new ChatRoomMemberAddedEvent(ROOM_ID, new ChatRoomMember(), Instant.now());
        var sent = new ChatMessageSentEvent(ROOM_ID, 500L, Instant.now());
        var removed = new ChatRoomMemberRemovedEvent(ROOM_ID, 7L, Instant.now());
        when(eventPublisher.events(any())).thenReturn(Flux.just(added, sent, removed));
        stubRoomForMember(1L);

        StepVerifier.create(subscribe("""
                        chatRoomId
                        chatRoom { id }
                        ... on ChatRoomMemberRemovedEvent { userId }
                        """))
                .assertNext(response -> assertNoRoom(response, "ChatRoomMemberAddedEvent"))
                .assertNext(response -> assertNoRoom(response, "ChatMessageSentEvent"))
                .assertNext(response -> {
                    assertNoRoom(response, "ChatRoomMemberRemovedEvent");
                    response.path("chatEvents.userId").entity(String.class).isEqualTo("7");
                })
                .verifyComplete();
    }

    @Test
    void chatEvents_twoEventsForOneMessage_eachResolvesItsMessage() {
        setAuthentication(TestConstants.principal(1L));
        var sent = new ChatMessageSentEvent(ROOM_ID, 500L, Instant.now());
        var updated = new ChatMessageUpdatedEvent(ROOM_ID, 500L, Instant.now());
        var message = new TextChatMessage();
        message.setId(500L);
        var messageDto = new TextChatMessageGraphQLDto();
        messageDto.setId(500L);

        when(eventPublisher.events(any())).thenReturn(Flux.just(sent, updated));
        when(chatMessageService.findMessagesWhereMember(Set.of(500L), 1L)).thenReturn(Map.of(500L, message));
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

    @Test
    void chatEvents_oneMessageEditedTwice_bothEqualEventsArriveWithTheMessage() {
        setAuthentication(TestConstants.principal(1L));
        Instant written = Instant.parse("2026-12-16T10:00:00Z");
        var message = new TextChatMessage();
        var messageDto = new TextChatMessageGraphQLDto();
        messageDto.setId(500L);

        when(eventPublisher.events(any()))
                .thenReturn(Flux.just(
                        new ChatMessageUpdatedEvent(ROOM_ID, 500L, written),
                        new ChatMessageUpdatedEvent(ROOM_ID, 500L, written)));
        when(chatMessageService.findMessagesWhereMember(Set.of(500L), 1L)).thenReturn(Map.of(500L, message));
        when(conversionService.convert(message, ChatMessageGraphQLDto.class)).thenReturn(messageDto);

        StepVerifier.create(subscribe("... on ChatMessageEvent { chatMessage { id } }")
                        .map(response -> response.path("chatEvents.chatMessage.id")
                                .entity(String.class)
                                .get()))
                .expectNext("500", "500")
                .verifyComplete();
    }

    @Test
    void chatMessage_twoEventsForOneMessageInOneBatch_eachGetsTheMessage() {
        var sent = new ChatMessageSentEvent(ROOM_ID, 500L, Instant.now());
        var updated = new ChatMessageUpdatedEvent(ROOM_ID, 500L, Instant.now());
        var message = new TextChatMessage();
        message.setId(500L);
        var messageDto = new TextChatMessageGraphQLDto();
        when(chatMessageService.findMessagesWhereMember(Set.of(500L), 1L)).thenReturn(Map.of(500L, message));
        when(conversionService.convert(message, ChatMessageGraphQLDto.class)).thenReturn(messageDto);

        assertThat(chatSubscriptionController.chatMessage(List.of(sent, updated), TestConstants.principal(1L)))
                .containsOnly(entry(sent, messageDto), entry(updated, messageDto));
    }

    @Test
    void chatEvents_streamsEmptyFlux_whenNoEvents() {
        var principal = TestConstants.principal(2L);
        setAuthentication(principal);

        when(eventPublisher.events(any())).thenReturn(Flux.empty());

        Flux<ChatMessageSentEvent> result =
                graphQlTester.document("""
                        subscription {
                          chatEvents {
                            __typename
                          }
                        }
                        """).executeSubscription().toFlux("chatEvents", ChatMessageSentEvent.class);

        StepVerifier.create(result).verifyComplete();
    }

    @Test
    void chatEvents_streamsMultipleEvents() {
        var principal = TestConstants.principal(3L);
        setAuthentication(principal);

        when(eventPublisher.events(any()))
                .thenReturn(Flux.just(
                        new ChatMessageSentEvent(10L, 500L, Instant.now()),
                        new ChatMessageSentEvent(20L, 501L, Instant.now())));

        Flux<ChatMessageSentEvent> result =
                graphQlTester.document("""
                        subscription {
                          chatEvents {
                            __typename
                          }
                        }
                        """).executeSubscription().toFlux("chatEvents", ChatMessageSentEvent.class);

        StepVerifier.create(result).expectNextCount(2).verifyComplete();
    }

    private Flux<GraphQlTester.Response> subscribe(String selection) {
        return graphQlTester
                .document("subscription { chatEvents { __typename %s } }".formatted(selection))
                .executeSubscription()
                .toFlux();
    }

    private void stubRoomForMember(Long memberId) {
        var room = new GroupChatRoom();
        room.setId(ROOM_ID);
        var roomDto = new GroupChatRoomGraphQLDto();
        roomDto.setId(ROOM_ID);
        when(chatRoomService.findRoomsWhereMember(Set.of(ROOM_ID), memberId)).thenReturn(Map.of(ROOM_ID, room));
        when(conversionService.convert(room, ChatRoomGraphQLDto.class)).thenReturn(roomDto);
    }

    private static void assertNoRoom(GraphQlTester.Response response, String typename) {
        response.errors()
                .verify()
                .path("chatEvents.__typename")
                .entity(String.class)
                .isEqualTo(typename)
                .path("chatEvents.chatRoomId")
                .entity(String.class)
                .isEqualTo(ROOM_ID.toString())
                .path("chatEvents.chatRoom")
                .valueIsNull();
    }
}
