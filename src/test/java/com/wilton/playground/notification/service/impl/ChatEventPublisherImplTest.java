package com.wilton.playground.notification.service.impl;

import static com.wilton.playground.common.test.TestConstants.USER_1_ID;
import static com.wilton.playground.common.test.TestConstants.USER_2_ID;
import static com.wilton.playground.common.test.TestConstants.principal;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.MAP;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.test.OverlappingPublishes;
import com.wilton.playground.common.test.OverlappingPublishes.Target;
import com.wilton.playground.notification.repository.ChatRoomMemberRepository;
import com.wilton.playground.notification.service.dto.event.ChatEvent;
import com.wilton.playground.notification.service.dto.event.ChatMessageSentEvent;
import com.wilton.playground.notification.service.dto.event.ChatRoomMemberRemovedEvent;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

class ChatEventPublisherImplTest {
    private static final Long ROOM_ID = 10L;

    @Mock
    private ChatRoomMemberRepository chatRoomMemberRepository;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        when(chatRoomMemberRepository.findUserIdsByChatRoomId(ROOM_ID)).thenReturn(List.of(USER_1_ID));
    }

    @Nested
    class Recipients {

        @Test
        void memberRemoved_reachesRemainingMembersAndThePersonRemoved() {
            ChatEventPublisherImpl publisher = new ChatEventPublisherImpl(chatRoomMemberRepository);
            ChatRoomMemberRemovedEvent removed = new ChatRoomMemberRemovedEvent();
            removed.setChatRoomId(ROOM_ID);
            removed.setUserId(USER_2_ID);
            removed.setCreatedDate(Instant.now());

            StepVerifier remaining = StepVerifier.create(publisher.events(principal(USER_1_ID)))
                    .expectNext(removed)
                    .thenCancel()
                    .verifyLater();
            StepVerifier personRemoved = StepVerifier.create(publisher.events(principal(USER_2_ID)))
                    .expectNext(removed)
                    .thenCancel()
                    .verifyLater();

            publisher.publish(removed);

            remaining.verify(Duration.ofSeconds(1));
            personRemoved.verify(Duration.ofSeconds(1));
        }

        @Test
        void messageEvent_reachesOnlyCurrentMembers() {
            ChatEventPublisherImpl publisher = new ChatEventPublisherImpl(chatRoomMemberRepository);
            ChatEvent message = chatMessageSentEvent(1L);

            StepVerifier member = StepVerifier.create(publisher.events(principal(USER_1_ID)))
                    .expectNext(message)
                    .thenCancel()
                    .verifyLater();
            StepVerifier formerMember = StepVerifier.create(publisher.events(principal(USER_2_ID)))
                    .expectSubscription()
                    .expectNoEvent(Duration.ofMillis(200))
                    .thenCancel()
                    .verifyLater();

            publisher.publish(message);

            member.verify(Duration.ofSeconds(1));
            formerMember.verify(Duration.ofSeconds(1));
        }
    }

    @Nested
    class LastSubscriberLeaves {
        private final List<ChatEvent> received = new ArrayList<>();
        private ChatEventPublisherImpl publisher;

        @BeforeEach
        void setUp() {
            publisher = new ChatEventPublisherImpl(chatRoomMemberRepository);
        }

        @Test
        void beforeANewcomerSubscribesToItsStream_theNewcomerReceivesTheNextEvent() {
            Disposable leaver = publisher.events(principal(USER_1_ID)).subscribe();
            Flux<ChatEvent> newcomersStream = publisher.events(principal(USER_1_ID));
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
            ChatEvent next = chatMessageSentEvent(1L);
            publisher.publish(next);
            assertThat(received).containsExactly(next);

            newcomer.dispose();
            assertThat(publisher).extracting("sinks", MAP).isEmpty();
        }
    }

    @Nested
    class ConcurrentPublishes {

        @Test
        void twoThreadsPublishingToOneMemberAtOnce_subscriberReceivesEveryEvent() throws Exception {
            OverlappingPublishes.assertBothArrive(chatMessageSentEvent(1L), chatMessageSentEvent(2L), () -> {
                ChatEventPublisherImpl publisher = new ChatEventPublisherImpl(chatRoomMemberRepository);
                return new Target<>(publisher.events(principal(USER_1_ID)), publisher::publish);
            });
        }
    }

    private static ChatEvent chatMessageSentEvent(Long chatMessageId) {
        ChatMessageSentEvent event = new ChatMessageSentEvent();
        event.setChatRoomId(ROOM_ID);
        event.setChatMessageId(chatMessageId);
        event.setCreatedDate(Instant.now());
        return event;
    }
}
