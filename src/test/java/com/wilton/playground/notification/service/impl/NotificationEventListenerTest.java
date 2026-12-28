package com.wilton.playground.notification.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.core.domain.GameInvitation;
import com.wilton.playground.core.service.GameInvitationService;
import com.wilton.playground.notification.domain.Notification;
import com.wilton.playground.notification.domain.NotificationTemplate;
import com.wilton.playground.notification.repository.NotificationRepository;
import com.wilton.playground.notification.service.NotificationEventPublisher;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import com.wilton.playground.notification.service.dto.event.NotificationEvent;
import com.wilton.playground.notification.service.impl.dto.CreateNotificationApplicationEvent;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.FollowRepository;
import com.wilton.playground.user.repository.FollowRequestRepository;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class NotificationEventListenerTest {

    private static final UUID CAUSE_ID = UUID.randomUUID();
    private static final Map<String, Object> TOKENS = Map.of("gameId", 42L);

    private NotificationEventListener listener;

    @Mock
    private NotificationRepository notificationRepository;

    @Mock
    private NotificationEventPublisher notificationEventPublisher;

    @Mock
    private PlaygroundUserRepository playgroundUserRepository;

    @Mock
    private FollowRepository followRepository;

    @Mock
    private FollowRequestRepository followRequestRepository;

    @Mock
    private GameInvitationService gameInvitationService;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        listener = new NotificationEventListener(
                notificationRepository,
                notificationEventPublisher,
                playgroundUserRepository,
                followRepository,
                followRequestRepository,
                gameInvitationService);
        when(playgroundUserRepository.getReferenceById(any()))
                .thenAnswer(invocation -> user(invocation.getArgument(0)));
        when(notificationRepository.saveAll(anyIterable())).thenAnswer(invocation -> {
            List<Notification> notifications = invocation.getArgument(0);
            notifications.forEach(notification ->
                    notification.setId(100L + notification.getUser().getId()));
            return notifications;
        });
    }

    @Nested
    class OnCreateNotification {

        @Test
        void oneRequestPerPerson_savesEach_andTellsEachPerson() {
            listener.onCreateNotification(
                    new CreateNotificationApplicationEvent(List.of(gameStartedFor(1L), gameStartedFor(2L))));

            assertThat(saved())
                    .extracting(
                            Notification::getCauseId,
                            Notification::getTemplate,
                            Notification::getTokenMap,
                            notification -> notification.getUser().getId(),
                            Notification::isRead)
                    .containsExactly(
                            tuple(CAUSE_ID, NotificationTemplate.GAME_STARTED, TOKENS, 1L, false),
                            tuple(CAUSE_ID, NotificationTemplate.GAME_STARTED, TOKENS, 2L, false));
            verify(notificationEventPublisher).publishAfterCommit(new NotificationEvent(1L, 101L));
            verify(notificationEventPublisher).publishAfterCommit(new NotificationEvent(2L, 102L));
        }

        @Test
        void aPersonAlreadyHasIt_onlyTheOthersAreSavedAndTold() {
            Notification existing = new Notification();
            existing.setCauseId(CAUSE_ID);
            existing.setTemplate(NotificationTemplate.GAME_STARTED);
            existing.setUser(user(1L));
            when(notificationRepository.findByCauseIdIn(Set.of(CAUSE_ID))).thenReturn(List.of(existing));

            listener.onCreateNotification(
                    new CreateNotificationApplicationEvent(List.of(gameStartedFor(1L), gameStartedFor(2L))));

            assertThat(saved())
                    .extracting(notification -> notification.getUser().getId())
                    .containsExactly(2L);
            verify(notificationEventPublisher).publishAfterCommit(new NotificationEvent(2L, 102L));
            verifyNoMoreInteractions(notificationEventPublisher);
        }

        @Test
        void onePersonTwoTemplatesOfOneCause_bothAreSaved() {
            listener.onCreateNotification(new CreateNotificationApplicationEvent(List.of(
                    gameStartedFor(1L),
                    new CreateNotificationRequest(CAUSE_ID, NotificationTemplate.ADDED_TO_GAME, 1L, TOKENS))));

            assertThat(saved())
                    .extracting(Notification::getTemplate)
                    .containsExactly(NotificationTemplate.GAME_STARTED, NotificationTemplate.ADDED_TO_GAME);
        }
    }

    @Nested
    class NoLongerSo {

        private static final List<CreateNotificationRequest> REQUESTS = List.of(
                request(NotificationTemplate.NEW_FOLLOWER, Map.of("followerId", 2)),
                request(NotificationTemplate.FOLLOW_REQUEST_APPROVED, Map.of("approverId", 3)),
                request(NotificationTemplate.FOLLOW_REQUEST_RECEIVED, Map.of("requesterId", 4, "requestId", 40)),
                request(
                        NotificationTemplate.GAME_INVITATION_RECEIVED,
                        Map.of("gameId", 5, "inviterId", 6, "invitationId", 50)));

        @Test
        void theFollowTheRequestAndTheInvitationAreThere_allAreSaved() {
            when(followRepository.existsByFollower_IdAndFollowing_Id(2L, 1L)).thenReturn(true);
            when(followRepository.existsByFollower_IdAndFollowing_Id(1L, 3L)).thenReturn(true);
            when(followRequestRepository.existsById(40L)).thenReturn(true);
            when(gameInvitationService.getInvitationsByIds(Set.of(50L))).thenReturn(List.of(new GameInvitation()));

            listener.onCreateNotification(new CreateNotificationApplicationEvent(REQUESTS));

            assertThat(saved()).hasSize(REQUESTS.size());
        }

        @Test
        void theyAreGone_noneIsSaved_andNobodyIsTold() {
            listener.onCreateNotification(new CreateNotificationApplicationEvent(REQUESTS));

            assertThat(saved()).isEmpty();
            verifyNoInteractions(notificationEventPublisher);
        }

        private static CreateNotificationRequest request(NotificationTemplate template, Map<String, Object> tokens) {
            return new CreateNotificationRequest(CAUSE_ID, template, 1L, tokens);
        }
    }

    private List<Notification> saved() {
        ArgumentCaptor<List<Notification>> saved = ArgumentCaptor.captor();
        verify(notificationRepository).saveAll(saved.capture());
        return saved.getValue();
    }

    private static CreateNotificationRequest gameStartedFor(Long recipientId) {
        return new CreateNotificationRequest(CAUSE_ID, NotificationTemplate.GAME_STARTED, recipientId, TOKENS);
    }

    private static PlaygroundUser user(Long id) {
        PlaygroundUser user = new PlaygroundUser();
        user.setId(id);
        return user;
    }
}
