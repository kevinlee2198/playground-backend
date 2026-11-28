package com.wilton.playground.notification.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.ChatRoomRole;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.domain.GroupChatRoom;
import com.wilton.playground.notification.repository.ChatRoomMemberRepository;
import com.wilton.playground.notification.repository.ChatRoomRepository;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.UploadTargetDecision;
import com.wilton.playground.user.domain.PlaygroundUser;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;

class ChatMediaUploadGuardTest {

    private static final Long ROOM_ID = 9L;

    private final PlaygroundPrincipal principal = TestConstants.principal(1L);

    @Mock
    private ChatRoomRepository chatRoomRepository;

    @Mock
    private ChatRoomMemberRepository chatRoomMemberRepository;

    @Mock
    private PermissionService permissionService;

    private ChatMediaUploadGuard guard;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        guard = new ChatMediaUploadGuard(chatRoomRepository, chatRoomMemberRepository, permissionService);
    }

    @Test
    void claimsOnlyChatMedia() {
        assertThat(guard.purposes()).containsExactly(UploadPurpose.CHAT_MEDIA);
    }

    @Test
    void missingRoom_isNotFound() {
        when(chatRoomRepository.findById(ROOM_ID)).thenReturn(Optional.empty());

        assertThat(check()).isEqualTo(new UploadTargetDecision.NotFound());
    }

    @Test
    void nonMember_isNotFound_beforeReadOnlyCheck() {
        stubRoom(Instant.now());
        stubPermissions(false, false);

        assertThat(check()).isEqualTo(new UploadTargetDecision.NotFound());
    }

    @Test
    void sendDenied_isDenied() {
        stubRoom(null);
        stubPermissions(true, false);

        assertThat(check()).isEqualTo(new UploadTargetDecision.Denied());
    }

    @Test
    void sendDenied_onReadOnlyRoom_isDenied_notUnavailable() {
        stubRoom(Instant.now());
        stubPermissions(true, false);

        assertThat(check()).isEqualTo(new UploadTargetDecision.Denied());
    }

    @Test
    void readOnlyRoom_isUnavailable() {
        stubRoom(Instant.now());
        stubPermissions(true, true);

        assertThat(check()).isEqualTo(new UploadTargetDecision.Unavailable("TARGET_READ_ONLY"));
    }

    @Test
    void member_isAllowed() {
        stubRoom(null);
        stubPermissions(true, true);

        assertThat(check()).isEqualTo(new UploadTargetDecision.Allowed());
    }

    @Test
    void readChecksChatRoom_sendChecksChatMessage() {
        stubRoom(null);
        stubPermissions(true, true);

        check();

        assertThat(checkedResources())
                .extracting(r -> r.getResource().getKind(), PermissionActionsOnResource::getResourceActions)
                .containsExactly(
                        tuple("chat-room", Set.of(PlaygroundResourceAction.READ)),
                        tuple("chat-message", Set.of(PlaygroundResourceAction.SEND)));
    }

    @Test
    void memberList_isLoadedOnce_andReachesBothChecks() {
        stubRoom(null);
        stubPermissions(true, true);

        check();

        verify(chatRoomMemberRepository, times(1)).findByChatRoom_Id(eq(ROOM_ID), any(), any(), any());
        assertThat(checkedResources())
                .allSatisfy(r -> assertThat(r.getResource().getAttributes()).containsKey("chat_room_member_ids"));
    }

    @Nested
    class DenialLogging {

        @Test
        void nonMember_logsReadNotFound() {
            stubRoom(null);
            stubPermissions(false, false);

            assertThat(warningsDuringCheck())
                    .containsExactly("authz_denied principalId=1 kind=chat-room id=9 action=READ outcome=NOT_FOUND");
        }

        @Test
        void sendDenied_logsSendDenied() {
            stubRoom(null);
            stubPermissions(true, false);

            assertThat(warningsDuringCheck())
                    .containsExactly("authz_denied principalId=1 kind=chat-room id=9 action=SEND outcome=DENIED");
        }

        @Test
        void readOnlyRoom_isNotADenial_andIsNotLogged() {
            stubRoom(Instant.now());
            stubPermissions(true, true);

            assertThat(warningsDuringCheck()).isEmpty();
        }

        private List<String> warningsDuringCheck() {
            Logger logger = (Logger) LoggerFactory.getLogger(ChatMediaUploadGuard.class);
            ListAppender<ILoggingEvent> appender = new ListAppender<>();
            appender.start();
            logger.addAppender(appender);
            try {
                check();
            } finally {
                logger.detachAppender(appender);
            }
            return appender.list.stream()
                    .filter(event -> event.getLevel() == Level.WARN)
                    .map(ILoggingEvent::getFormattedMessage)
                    .toList();
        }
    }

    private UploadTargetDecision check() {
        return guard.check(UploadPurpose.CHAT_MEDIA, ROOM_ID, principal);
    }

    private List<PermissionActionsOnResource> checkedResources() {
        ArgumentCaptor<PermissionActionsOnResource> captor = ArgumentCaptor.forClass(PermissionActionsOnResource.class);
        verify(permissionService, times(2)).hasPermission(any(PermissionPrincipal.class), captor.capture());
        return captor.getAllValues();
    }

    private void stubRoom(Instant readOnlyAt) {
        GroupChatRoom room = new GroupChatRoom();
        room.setId(ROOM_ID);
        room.setReadOnlyAt(readOnlyAt);
        when(chatRoomRepository.findById(ROOM_ID)).thenReturn(Optional.of(room));

        PlaygroundUser user = new PlaygroundUser();
        user.setId(1L);
        ChatRoomMember member = new ChatRoomMember();
        member.setUser(user);
        member.setRole(ChatRoomRole.MEMBER);
        when(chatRoomMemberRepository.findByChatRoom_Id(eq(ROOM_ID), any(), any(), any()))
                .thenReturn(Window.from(List.of(member), p -> ScrollPosition.offset()));
    }

    private void stubPermissions(boolean canRead, boolean canSend) {
        when(permissionService.hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class)))
                .thenReturn(Map.of(PlaygroundResourceAction.READ, canRead, PlaygroundResourceAction.SEND, canSend));
    }
}
