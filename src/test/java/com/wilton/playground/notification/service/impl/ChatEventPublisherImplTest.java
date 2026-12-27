package com.wilton.playground.notification.service.impl;

import static com.wilton.playground.common.test.TestConstants.USER_1_ID;
import static com.wilton.playground.common.test.TestConstants.USER_2_ID;
import static com.wilton.playground.common.test.TestConstants.principal;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;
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

            List<ChatEvent> toMember = new ArrayList<>();
            List<ChatEvent> toFormerMember = new ArrayList<>();
            publisher.events(principal(USER_1_ID)).subscribe(toMember::add);
            publisher.events(principal(USER_2_ID)).subscribe(toFormerMember::add);

            publisher.publish(message);

            assertThat(toMember).containsExactly(message);
            assertThat(toFormerMember).isEmpty();
        }
    }

    @Nested
    class AfterCommit {
        private final List<ChatEvent> received = new ArrayList<>();
        private final ChatEvent message = chatMessageSentEvent(1L);

        @BeforeEach
        void setUp() {
            TransactionSynchronizationManager.initSynchronization();
            ChatEventPublisherImpl publisher = new ChatEventPublisherImpl(chatRoomMemberRepository);
            publisher.events(principal(USER_1_ID)).subscribe(received::add);
            publisher.publishAfterCommit(message);
        }

        @AfterEach
        void tearDown() {
            TransactionSynchronizationManager.clearSynchronization();
        }

        @Test
        void committed_sendsTheEvent() {
            commit();

            assertThat(received).containsExactly(message);
        }

        @Test
        void rolledBack_sendsNothing() {
            TransactionSynchronizationUtils.triggerAfterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);

            assertThat(received).isEmpty();
        }

        @Test
        void eventCannotBeSent_theSavedChangeStillCountsAsDone() {
            when(chatRoomMemberRepository.findUserIdsByChatRoomId(ROOM_ID))
                    .thenThrow(new TransientDataAccessResourceException("the members cannot be read"));

            assertThatCode(this::commit).doesNotThrowAnyException();
        }

        private void commit() {
            TransactionSynchronizationUtils.triggerAfterCommit();
            TransactionSynchronizationUtils.triggerAfterCompletion(TransactionSynchronization.STATUS_COMMITTED);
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
