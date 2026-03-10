package com.wilton.playground.notification.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.notification.controller.dto.event.NotificationEventGraphQLDto;
import com.wilton.playground.notification.service.NotificationEventPublisher;
import com.wilton.playground.notification.service.NotificationService;
import com.wilton.playground.notification.service.dto.event.NotificationEvent;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

@GraphQlTest(NotificationSubscriptionController.class)
class NotificationSubscriptionControllerGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private NotificationEventPublisher eventPublisher;

    @MockitoBean
    private NotificationService notificationService;

    @MockitoBean
    private ConversionService conversionService;

    // =========================================================================
    // Subscription: notificationEvents
    // =========================================================================

    @Test
    void notificationEvents_streamsEvents() {
        var principal = createPrincipal("user-1");
        setAuthentication(principal);

        var notificationEvent = mock(NotificationEvent.class);
        var eventDto = new NotificationEventGraphQLDto();
        eventDto.setNotificationId(1L);

        when(eventPublisher.events(any())).thenReturn(Flux.just(notificationEvent));
        when(conversionService.convert(any(NotificationEvent.class), eq(NotificationEventGraphQLDto.class)))
                .thenReturn(eventDto);

        Flux<NotificationEventGraphQLDto> result = graphQlTester
                .document(
                        """
                        subscription {
                          notificationEvents {
                            __typename
                          }
                        }
                        """)
                .executeSubscription()
                .toFlux("notificationEvents", NotificationEventGraphQLDto.class);

        StepVerifier.create(result).expectNextCount(1).verifyComplete();
    }

    @Test
    void notificationEvents_streamsEmptyFlux_whenNoEvents() {
        var principal = createPrincipal("user-2");
        setAuthentication(principal);

        when(eventPublisher.events(any())).thenReturn(Flux.empty());

        Flux<NotificationEventGraphQLDto> result = graphQlTester
                .document(
                        """
                        subscription {
                          notificationEvents {
                            __typename
                          }
                        }
                        """)
                .executeSubscription()
                .toFlux("notificationEvents", NotificationEventGraphQLDto.class);

        StepVerifier.create(result).verifyComplete();
    }

    @Test
    void notificationEvents_streamsMultipleEvents() {
        var principal = createPrincipal("user-3");
        setAuthentication(principal);

        var notificationEvent1 = mock(NotificationEvent.class);
        var notificationEvent2 = mock(NotificationEvent.class);

        var eventDto1 = new NotificationEventGraphQLDto();
        eventDto1.setNotificationId(10L);

        var eventDto2 = new NotificationEventGraphQLDto();
        eventDto2.setNotificationId(20L);

        when(eventPublisher.events(any())).thenReturn(Flux.just(notificationEvent1, notificationEvent2));
        when(conversionService.convert(eq(notificationEvent1), eq(NotificationEventGraphQLDto.class)))
                .thenReturn(eventDto1);
        when(conversionService.convert(eq(notificationEvent2), eq(NotificationEventGraphQLDto.class)))
                .thenReturn(eventDto2);

        Flux<NotificationEventGraphQLDto> result = graphQlTester
                .document(
                        """
                        subscription {
                          notificationEvents {
                            __typename
                          }
                        }
                        """)
                .executeSubscription()
                .toFlux("notificationEvents", NotificationEventGraphQLDto.class);

        StepVerifier.create(result).expectNextCount(2).verifyComplete();
    }
}
