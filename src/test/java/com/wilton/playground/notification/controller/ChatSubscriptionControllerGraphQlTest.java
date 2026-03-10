package com.wilton.playground.notification.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.notification.controller.dto.event.ChatEventGraphQLDto;
import com.wilton.playground.notification.controller.dto.event.ChatMessageSentEventGraphQLDto;
import com.wilton.playground.notification.service.ChatEventPublisher;
import com.wilton.playground.notification.service.ChatMessageService;
import com.wilton.playground.notification.service.ChatRoomService;
import com.wilton.playground.notification.service.dto.event.ChatMessageEvent;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

@GraphQlTest(ChatSubscriptionController.class)
class ChatSubscriptionControllerGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private ChatEventPublisher eventPublisher;

    @MockitoBean
    private ChatMessageService chatMessageService;

    @MockitoBean
    private ChatRoomService chatRoomService;

    @MockitoBean
    private ConversionService conversionService;

    // =========================================================================
    // Subscription: chatEvents
    // =========================================================================

    @Test
    void chatEvents_streamsEvents() {
        setAuthentication(createPrincipal("user1"));

        var chatMessageEvent = mock(ChatMessageEvent.class);

        var eventDto = new ChatMessageSentEventGraphQLDto();
        eventDto.setChatRoomId(42L);
        eventDto.setCreatedDate(Instant.now());

        when(eventPublisher.events(any())).thenReturn(Flux.just(chatMessageEvent));
        when(conversionService.convert(any(ChatMessageEvent.class), eq(ChatEventGraphQLDto.class)))
                .thenReturn(eventDto);

        Flux<ChatMessageSentEventGraphQLDto> result = graphQlTester
                .document(
                        """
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

        StepVerifier.create(result).expectNextCount(1).thenCancel().verify(Duration.ofSeconds(10));
    }

    @Test
    void chatEvents_streamsEmptyFlux_whenNoEvents() {
        setAuthentication(createPrincipal("user2"));

        when(eventPublisher.events(any())).thenReturn(Flux.empty());

        Flux<ChatMessageSentEventGraphQLDto> result = graphQlTester
                .document(
                        """
                        subscription {
                          chatEvents {
                            __typename
                          }
                        }
                        """)
                .executeSubscription()
                .toFlux("chatEvents", ChatMessageSentEventGraphQLDto.class);

        StepVerifier.create(result).expectComplete().verify(Duration.ofSeconds(10));
    }

    @Test
    void chatEvents_streamsMultipleEvents() {
        setAuthentication(createPrincipal("user3"));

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
                .document(
                        """
                        subscription {
                          chatEvents {
                            __typename
                          }
                        }
                        """)
                .executeSubscription()
                .toFlux("chatEvents", ChatMessageSentEventGraphQLDto.class);

        StepVerifier.create(result).expectNextCount(2).thenCancel().verify(Duration.ofSeconds(10));
    }
}
