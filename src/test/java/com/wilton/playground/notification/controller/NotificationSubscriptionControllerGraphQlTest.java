package com.wilton.playground.notification.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.notification.controller.dto.NewFollowerNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.NotificationGraphQLDto;
import com.wilton.playground.notification.domain.Notification;
import com.wilton.playground.notification.service.NotificationEventPublisher;
import com.wilton.playground.notification.service.NotificationService;
import com.wilton.playground.notification.service.dto.event.NotificationEvent;
import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;
import reactor.test.publisher.TestPublisher;

@GraphQlTest(NotificationSubscriptionController.class)
class NotificationSubscriptionControllerGraphQlTest extends AbstractGraphQlTest {
    private static final Duration TIMEOUT = Duration.ofSeconds(5);
    private static final NotificationEvent NONE_ARRIVED = new NotificationEvent(1L, null);

    @MockitoBean
    private NotificationEventPublisher eventPublisher;

    @MockitoBean
    private NotificationService notificationService;

    @MockitoBean
    private ConversionService conversionService;

    private final PlaygroundPrincipal principal = TestConstants.principal(1L);
    private final TestPublisher<NotificationEvent> events = TestPublisher.create();

    @BeforeEach
    void setUp() {
        setAuthentication(principal);
        when(eventPublisher.subscribe(1L)).thenReturn(events.flux());
    }

    @Test
    void theNumberIsReadForEachEvent() {
        when(notificationService.countUnread(principal)).thenReturn(3, 0);

        StepVerifier.create(responses())
                .then(() -> events.next(NONE_ARRIVED))
                .assertNext(response -> assertUnreadCount(response, 3))
                .then(() -> events.next(NONE_ARRIVED))
                .assertNext(response -> assertUnreadCount(response, 0))
                .thenCancel()
                .verify(TIMEOUT);
    }

    @Test
    void theNotificationIsReadOnlyWhenOneArrived() {
        Notification arrived = new Notification();
        NewFollowerNotificationGraphQLDto entry = new NewFollowerNotificationGraphQLDto();
        entry.setId(10L);
        when(notificationService.getNotification(10L, principal)).thenReturn(Optional.of(arrived));
        when(conversionService.convert(arrived, NotificationGraphQLDto.class)).thenReturn(entry);

        StepVerifier.create(responses())
                .then(() -> events.next(NONE_ARRIVED))
                .assertNext(response -> {
                    response.path("notificationEvents.notification").valueIsNull();
                    verify(notificationService, never()).getNotification(any(), any());
                })
                .then(() -> events.next(new NotificationEvent(1L, 10L)))
                .assertNext(response -> response.path("notificationEvents.notification.id")
                        .entity(String.class)
                        .isEqualTo("10"))
                .thenCancel()
                .verify(TIMEOUT);
    }

    @Test
    void countingFails_theSubscriptionEndsWithAnError() {
        when(notificationService.countUnread(principal)).thenThrow(new IllegalStateException("no connection"));

        StepVerifier.create(responses())
                .then(() -> events.next(NONE_ARRIVED))
                .expectError()
                .verify(TIMEOUT);

        events.assertCancelled();
    }

    private Flux<GraphQlTester.Response> responses() {
        return graphQlTester
                .document("subscription { notificationEvents { unreadCount notification { __typename id } } }")
                .executeSubscription()
                .toFlux();
    }

    private static void assertUnreadCount(GraphQlTester.Response response, int expected) {
        response.path("notificationEvents.unreadCount").entity(Integer.class).isEqualTo(expected);
    }
}
