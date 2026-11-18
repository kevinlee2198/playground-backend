package com.wilton.playground.notification.service.impl;

import static com.wilton.playground.common.test.TestConstants.USER_1_ID;
import static com.wilton.playground.common.test.TestConstants.principal;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.shared.ChatRoomRole;
import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.domain.GroupChatRoom;
import com.wilton.playground.notification.repository.ChatRoomRepository;
import com.wilton.playground.notification.service.dto.event.ChatEvent;
import com.wilton.playground.notification.service.dto.event.ChatMessageSentEvent;
import com.wilton.playground.user.domain.PlaygroundUser;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import reactor.core.Disposable;

class ChatEventPublisherImplTest {
    private static final Long ROOM_ID = 10L;

    @Mock
    private ChatRoomRepository chatRoomRepository;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        when(chatRoomRepository.findById(ROOM_ID)).thenReturn(Optional.of(roomWithOneMember()));
    }

    @Nested
    class ConcurrentPublishes {
        private static final int ROUNDS = 10;
        private static final Duration WAIT = Duration.ofSeconds(5);

        /**
         * Each round holds A's emit open inside the subscriber until B has either returned from {@code publish} or is
         * blocked waiting for A, so the two publishes always overlap.
         */
        @Test
        void twoThreadsPublishingToOneMemberAtOnce_subscriberReceivesEveryEvent() throws Exception {
            ExecutorService executor = Executors.newFixedThreadPool(2);
            try {
                for (int round = 0; round < ROUNDS; round++) {
                    int i = round;
                    ChatEventPublisherImpl publisher = new ChatEventPublisherImpl(chatRoomRepository);
                    ChatEvent eventA = chatMessageSentEvent(1L);
                    ChatEvent eventB = chatMessageSentEvent(2L);
                    List<ChatEvent> received = new CopyOnWriteArrayList<>();
                    CountDownLatch aInsideEmit = new CountDownLatch(1);
                    AtomicReference<Thread> bThread = new AtomicReference<>();
                    AtomicBoolean bReturned = new AtomicBoolean();
                    AtomicBoolean holdTimedOut = new AtomicBoolean();

                    Disposable sub = publisher.events(principal(USER_1_ID)).subscribe(event -> {
                        received.add(event);
                        if (event == eventA) {
                            aInsideEmit.countDown();
                            holdTimedOut.set(!awaitReturnedOrBlocked(bReturned, bThread));
                        }
                    });
                    try {
                        Future<?> a = executor.submit(() -> publisher.publish(eventA));
                        Future<?> b = executor.submit(() -> {
                            bThread.set(Thread.currentThread());
                            assertThat(aInsideEmit.await(WAIT.toMillis(), TimeUnit.MILLISECONDS))
                                    .as("round %d: A reached the subscriber", i)
                                    .isTrue();
                            publisher.publish(eventB);
                            bReturned.set(true);
                            return null;
                        });
                        a.get(WAIT.toMillis(), TimeUnit.MILLISECONDS);
                        b.get(WAIT.toMillis(), TimeUnit.MILLISECONDS);
                    } finally {
                        sub.dispose();
                    }

                    assertThat(holdTimedOut)
                            .as("round %d: B neither returned nor blocked while A was emitting", i)
                            .isFalse();
                    assertThat(received).as("round %d", i).containsExactlyInAnyOrder(eventA, eventB);
                }
            } finally {
                executor.shutdownNow();
            }
        }

        private static boolean awaitReturnedOrBlocked(AtomicBoolean returned, AtomicReference<Thread> thread) {
            long deadline = System.nanoTime() + WAIT.toNanos();
            while (!returned.get() && !isBlocked(thread.get())) {
                if (System.nanoTime() - deadline > 0) {
                    return false;
                }
                Thread.onSpinWait();
            }
            return true;
        }

        private static boolean isBlocked(Thread thread) {
            return thread != null && thread.getState() == Thread.State.BLOCKED;
        }

        private static ChatEvent chatMessageSentEvent(Long chatMessageId) {
            ChatMessageSentEvent event = new ChatMessageSentEvent();
            event.setChatRoomId(ROOM_ID);
            event.setChatMessageId(chatMessageId);
            event.setCreatedDate(Instant.now());
            return event;
        }
    }

    private static GroupChatRoom roomWithOneMember() {
        PlaygroundUser user = new PlaygroundUser();
        user.setId(USER_1_ID);
        ChatRoomMember member = new ChatRoomMember();
        member.setId(1L);
        member.setUser(user);
        member.setRole(ChatRoomRole.MEMBER);
        GroupChatRoom room = new GroupChatRoom();
        room.setId(ROOM_ID);
        room.setName("Test Group");
        member.setChatRoom(room);
        room.setMembers(Set.of(member));
        return room;
    }
}
