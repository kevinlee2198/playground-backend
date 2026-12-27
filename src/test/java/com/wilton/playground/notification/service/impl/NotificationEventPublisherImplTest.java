package com.wilton.playground.notification.service.impl;

import static com.wilton.playground.common.test.TestConstants.USER_1_ID;
import static com.wilton.playground.common.test.TestConstants.USER_2_ID;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.notification.service.dto.event.NotificationEvent;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class NotificationEventPublisherImplTest {
    private final NotificationEventPublisherImpl publisher = new NotificationEventPublisherImpl();

    @Test
    void subscriber_getsAnEventWithoutANotification_thenOnlyTheirOwnEvents() {
        List<NotificationEvent> toThePerson = new ArrayList<>();
        List<NotificationEvent> toSomeoneElse = new ArrayList<>();
        publisher.subscribe(USER_1_ID).subscribe(toThePerson::add);
        publisher.subscribe(USER_2_ID).subscribe(toSomeoneElse::add);
        NotificationEvent event = new NotificationEvent(USER_1_ID, 1L);

        publisher.publish(event);

        assertThat(toThePerson).containsExactly(new NotificationEvent(USER_1_ID, null), event);
        assertThat(toSomeoneElse).containsExactly(new NotificationEvent(USER_2_ID, null));
    }
}
