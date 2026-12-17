package com.wilton.playground.notification.service.impl;

import static com.wilton.playground.common.test.TestConstants.USER_1_ID;
import static com.wilton.playground.common.test.TestConstants.USER_2_ID;
import static com.wilton.playground.common.test.TestConstants.principal;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.shared.ChatRoomRole;
import com.wilton.playground.common.test.OverlappingPublishes;
import com.wilton.playground.common.test.OverlappingPublishes.Target;
import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.domain.GroupChatRoom;
import com.wilton.playground.notification.repository.ChatRoomRepository;
import com.wilton.playground.notification.service.dto.event.ChatEvent;
import com.wilton.playground.notification.service.dto.event.ChatMessageSentEvent;
import com.wilton.playground.notification.service.dto.event.ChatRoomMemberRemovedEvent;
import com.wilton.playground.user.domain.PlaygroundUser;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import reactor.test.StepVerifier;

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
    class Recipients {

        @Test
        void memberRemoved_reachesRemainingMembersAndThePersonRemoved() {
            ChatEventPublisherImpl publisher = new ChatEventPublisherImpl(chatRoomRepository);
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
            ChatEventPublisherImpl publisher = new ChatEventPublisherImpl(chatRoomRepository);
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
    class ConcurrentPublishes {

        @Test
        void twoThreadsPublishingToOneMemberAtOnce_subscriberReceivesEveryEvent() throws Exception {
            OverlappingPublishes.assertBothArrive(chatMessageSentEvent(1L), chatMessageSentEvent(2L), () -> {
                ChatEventPublisherImpl publisher = new ChatEventPublisherImpl(chatRoomRepository);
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
