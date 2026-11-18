package com.wilton.playground.notification.service.impl;

import static com.wilton.playground.common.test.TestConstants.USER_1_ID;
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
import com.wilton.playground.user.domain.PlaygroundUser;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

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

        @Test
        void twoThreadsPublishingToOneMemberAtOnce_subscriberReceivesEveryEvent() throws Exception {
            OverlappingPublishes.assertBothArrive(chatMessageSentEvent(1L), chatMessageSentEvent(2L), () -> {
                ChatEventPublisherImpl publisher = new ChatEventPublisherImpl(chatRoomRepository);
                return new Target<>(publisher.events(principal(USER_1_ID)), publisher::publish);
            });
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
