package com.wilton.playground.notification.service.impl;

import static com.wilton.playground.common.test.TestConstants.USER_1_ID;
import static com.wilton.playground.common.test.TestConstants.USER_2_ID;
import static com.wilton.playground.common.test.TestConstants.principal;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.MAP;

import com.wilton.playground.common.test.OverlappingPublishes;
import com.wilton.playground.common.test.OverlappingPublishes.Target;
import com.wilton.playground.notification.service.dto.event.NotificationEvent;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;

class NotificationEventPublisherImplTest {

    @Test
    void event_reachesOnlyThePersonItIsFor() {
        NotificationEventPublisherImpl publisher = new NotificationEventPublisherImpl();
        NotificationEvent event = notificationEvent(1L);
        List<NotificationEvent> toThePerson = new ArrayList<>();
        List<NotificationEvent> toSomeoneElse = new ArrayList<>();
        publisher.events(principal(USER_1_ID)).subscribe(toThePerson::add);
        publisher.events(principal(USER_2_ID)).subscribe(toSomeoneElse::add);

        publisher.publish(event);

        assertThat(toThePerson).containsExactly(event);
        assertThat(toSomeoneElse).isEmpty();
    }

    @Nested
    class LastSubscriberLeaves {
        private final NotificationEventPublisherImpl publisher = new NotificationEventPublisherImpl();
        private final List<NotificationEvent> received = new ArrayList<>();

        @Test
        void beforeANewcomerSubscribesToItsStream_theNewcomerReceivesTheNextEvent() {
            Disposable leaver = publisher.events(principal(USER_1_ID)).subscribe();
            Flux<NotificationEvent> newcomersStream = publisher.events(principal(USER_1_ID));
            leaver.dispose();

            assertReceivesTheNextEventAndIsForgotten(newcomersStream.subscribe(received::add));
        }

        @Test
        void whileANewcomerIsAttaching_theNewcomerReceivesTheNextEvent() {
            Disposable leaver = publisher.events(principal(USER_1_ID)).subscribe();
            Disposable newcomer = publisher
                    .events(principal(USER_1_ID))
                    .doOnSubscribe(_ -> leaver.dispose())
                    .subscribe(received::add);

            assertReceivesTheNextEventAndIsForgotten(newcomer);
        }

        private void assertReceivesTheNextEventAndIsForgotten(Disposable newcomer) {
            NotificationEvent next = notificationEvent(1L);
            publisher.publish(next);
            assertThat(received).containsExactly(next);

            newcomer.dispose();
            assertThat(publisher).extracting("sinks", MAP).isEmpty();
        }
    }

    @Nested
    class ConcurrentPublishes {

        @Test
        void twoThreadsPublishingToOneUserAtOnce_subscriberReceivesEveryEvent() throws Exception {
            OverlappingPublishes.assertBothArrive(notificationEvent(1L), notificationEvent(2L), () -> {
                NotificationEventPublisherImpl publisher = new NotificationEventPublisherImpl();
                return new Target<>(publisher.events(principal(USER_1_ID)), publisher::publish);
            });
        }
    }

    private static NotificationEvent notificationEvent(Long notificationId) {
        NotificationEvent event = new NotificationEvent();
        event.setUserId(USER_1_ID);
        event.setNotificationId(notificationId);
        return event;
    }
}
