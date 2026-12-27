package com.wilton.playground.notification.service.impl;

import static com.wilton.playground.common.test.TestConstants.USER_1_ID;
import static com.wilton.playground.common.test.TestConstants.USER_2_ID;
import static com.wilton.playground.common.test.TestConstants.principal;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.when;

import com.wilton.playground.notification.repository.ChatRoomMemberRepository;
import com.wilton.playground.notification.service.dto.event.ChatEvent;
import com.wilton.playground.notification.service.dto.event.ChatEventsStartedEvent;
import com.wilton.playground.notification.service.dto.event.ChatMessageSentEvent;
import com.wilton.playground.notification.service.dto.event.ChatRoomEvent;
import com.wilton.playground.notification.service.dto.event.ChatRoomMemberRemovedEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.LongStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.reactivestreams.Subscription;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;
import reactor.core.publisher.BaseSubscriber;

class ChatEventPublisherImplTest {
    private static final Long ROOM_ID = 10L;
    private static final ChatEvent STARTED = new ChatEventsStartedEvent();
    private static final ChatRoomEvent MESSAGE = new ChatMessageSentEvent(ROOM_ID, 1L);

    @Mock
    private ChatRoomMemberRepository chatRoomMemberRepository;

    private ChatEventPublisherImpl publisher;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        when(chatRoomMemberRepository.findUserIdsByChatRoomId(ROOM_ID)).thenReturn(List.of(USER_1_ID));
        publisher = new ChatEventPublisherImpl(chatRoomMemberRepository);
    }

    @Nested
    class Recipients {

        @Test
        void memberRemoved_reachesRemainingMembersAndThePersonRemoved() {
            List<ChatEvent> toMember = receivedBy(USER_1_ID);
            List<ChatEvent> toPersonRemoved = receivedBy(USER_2_ID);
            ChatRoomEvent removed = new ChatRoomMemberRemovedEvent(ROOM_ID, USER_2_ID);

            publisher.publish(removed);

            assertThat(toMember).containsExactly(STARTED, removed);
            assertThat(toPersonRemoved).containsExactly(STARTED, removed);
        }

        @Test
        void messageEvent_reachesOnlyCurrentMembers() {
            List<ChatEvent> toMember = receivedBy(USER_1_ID);
            List<ChatEvent> toFormerMember = receivedBy(USER_2_ID);

            publisher.publish(MESSAGE);

            assertThat(toMember).containsExactly(STARTED, MESSAGE);
            assertThat(toFormerMember).containsExactly(STARTED);
        }
    }

    @Nested
    class Devices {

        @Test
        void aSlowDevice_doesNotCostAnotherOneItsEvents() {
            publisher.events(principal(USER_1_ID)).subscribe(new BaseSubscriber<>() {
                @Override
                protected void hookOnSubscribe(Subscription subscription) {}
            });
            List<ChatEvent> received = receivedBy(USER_1_ID);
            List<ChatRoomEvent> sent = LongStream.range(0, 300)
                    .<ChatRoomEvent>mapToObj(messageId -> new ChatMessageSentEvent(ROOM_ID, messageId))
                    .toList();

            sent.forEach(publisher::publish);

            assertThat(received).startsWith(STARTED).hasSize(301).containsAll(sent);
        }

        @Test
        void aMessageSentWhileADeviceHandlesItsFirstEvent_isNotMissed() {
            List<ChatEvent> received = new ArrayList<>();
            publisher
                    .events(principal(USER_1_ID))
                    .doOnNext(event -> {
                        if (event.equals(STARTED)) {
                            publisher.publish(MESSAGE);
                        }
                    })
                    .subscribe(received::add);

            assertThat(received).containsExactly(STARTED, MESSAGE);
        }
    }

    @Nested
    class AfterCommit {
        private List<ChatEvent> received;

        @BeforeEach
        void setUp() {
            TransactionSynchronizationManager.initSynchronization();
            received = receivedBy(USER_1_ID);
            publisher.publishAfterCommit(MESSAGE);
        }

        @AfterEach
        void tearDown() {
            TransactionSynchronizationManager.clearSynchronization();
        }

        @Test
        void committed_sendsTheEvent() {
            commit();

            assertThat(received).containsExactly(STARTED, MESSAGE);
        }

        @Test
        void rolledBack_sendsNothing() {
            TransactionSynchronizationUtils.triggerAfterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);

            assertThat(received).containsExactly(STARTED);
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

    private List<ChatEvent> receivedBy(Long userId) {
        List<ChatEvent> received = new ArrayList<>();
        publisher.events(principal(userId)).subscribe(received::add);
        return received;
    }
}
