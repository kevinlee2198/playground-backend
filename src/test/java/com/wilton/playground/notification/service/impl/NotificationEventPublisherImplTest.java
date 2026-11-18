package com.wilton.playground.notification.service.impl;

import static com.wilton.playground.common.test.TestConstants.USER_1_ID;
import static com.wilton.playground.common.test.TestConstants.principal;

import com.wilton.playground.common.test.OverlappingPublishes;
import com.wilton.playground.common.test.OverlappingPublishes.Target;
import com.wilton.playground.notification.service.dto.event.NotificationEvent;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class NotificationEventPublisherImplTest {

    @Nested
    class ConcurrentPublishes {

        @Test
        void twoThreadsPublishingToOneUserAtOnce_subscriberReceivesEveryEvent() throws Exception {
            OverlappingPublishes.assertBothArrive(notificationEvent(1L), notificationEvent(2L), () -> {
                NotificationEventPublisherImpl publisher = new NotificationEventPublisherImpl();
                return new Target<>(publisher.events(principal(USER_1_ID)), publisher::publish);
            });
        }

        private static NotificationEvent notificationEvent(Long notificationId) {
            NotificationEvent event = new NotificationEvent();
            event.setUserId(USER_1_ID);
            event.setNotificationId(notificationId);
            return event;
        }
    }
}
