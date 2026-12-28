package com.wilton.playground.notification.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.notification.domain.Notification;
import com.wilton.playground.notification.domain.NotificationTemplate;
import com.wilton.playground.user.domain.PlaygroundUser;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class NotificationRepositoryTest extends AbstractDataJpaTest {

    private static final Long TARGET_ID = 1L;
    private static final Long REQUESTER_ID = 2L;
    private static final Long OTHER_TARGET_ID = 4L;

    @Autowired
    private NotificationRepository notificationRepository;

    @Autowired
    private EntityManager entityManager;

    @BeforeEach
    void setUp() {
        insertUser(TARGET_ID, "target");
        insertUser(REQUESTER_ID, "requester");
        insertUser(OTHER_TARGET_ID, "other-target");
    }

    @Nested
    class CountUnread {

        @Test
        void countsThePersonsUnreadOnes() {
            insertNotification(TARGET_ID, NotificationTemplate.NEW_FOLLOWER, false, Map.of());
            insertNotification(TARGET_ID, NotificationTemplate.GAME_STARTED, false, Map.of());
            insertNotification(TARGET_ID, NotificationTemplate.GAME_STARTED, true, Map.of());
            insertNotification(OTHER_TARGET_ID, NotificationTemplate.GAME_STARTED, false, Map.of());
            entityManager.flush();

            assertThat(notificationRepository.countByUser_IdAndIsReadFalse(TARGET_ID))
                    .isEqualTo(2);
            assertThat(notificationRepository.countByUser_IdAndIsReadFalse(REQUESTER_ID))
                    .isZero();
        }
    }

    @Nested
    class ReadUpTo {

        private static final Instant UP_TO = Instant.parse("2026-04-01T18:00:00.123456Z");

        @Test
        void marksThePersonsUnreadOnesUpToTheDate_toTheMicrosecond() {
            Long before = insertNotification(TARGET_ID, false, UP_TO.minus(1, ChronoUnit.DAYS));
            Long atTheDate = insertNotification(TARGET_ID, false, UP_TO);
            Long after = insertNotification(TARGET_ID, false, UP_TO.plus(1, ChronoUnit.MICROS));
            Long alreadyRead = insertNotification(TARGET_ID, true, UP_TO);
            Long someoneElses = insertNotification(OTHER_TARGET_ID, false, UP_TO);
            entityManager.clear();

            assertThat(notificationRepository.readUpTo(TARGET_ID, UP_TO)).isEqualTo(2);

            assertThat(idsWhereRead(true)).containsExactlyInAnyOrder(before, atTheDate, alreadyRead);
            assertThat(idsWhereRead(false)).containsExactlyInAnyOrder(after, someoneElses);
            assertThat(notificationRepository.readUpTo(TARGET_ID, UP_TO)).isZero();
        }

        private Long insertNotification(Long userId, boolean read, Instant createdDate) {
            Long id = NotificationRepositoryTest.this.insertNotification(
                    userId, NotificationTemplate.NEW_FOLLOWER, read, Map.of());
            entityManager.flush();
            entityManager
                    .createNativeQuery("UPDATE notification SET created_date = :createdDate WHERE id = :id")
                    .setParameter("createdDate", createdDate)
                    .setParameter("id", id)
                    .executeUpdate();
            return id;
        }

        private List<Long> idsWhereRead(boolean read) {
            return entityManager
                    .createQuery("SELECT n.id FROM Notification n WHERE n.isRead = :read", Long.class)
                    .setParameter("read", read)
                    .getResultList();
        }
    }

    @Nested
    class DeleteFollowRequestReceivedNotifications {

        @Test
        void deletesTheNotificationsOfTheRequest_readOrNot() {
            insertNotification(TARGET_ID, NotificationTemplate.FOLLOW_REQUEST_RECEIVED, false, requestTokens(11L));
            insertNotification(TARGET_ID, NotificationTemplate.FOLLOW_REQUEST_RECEIVED, true, requestTokens(11L));
            Long laterRequestOfTheSamePerson = insertNotification(
                    TARGET_ID, NotificationTemplate.FOLLOW_REQUEST_RECEIVED, false, requestTokens(12L));
            Long otherTarget = insertNotification(
                    OTHER_TARGET_ID, NotificationTemplate.FOLLOW_REQUEST_RECEIVED, false, requestTokens(11L));
            Long otherTemplate =
                    insertNotification(TARGET_ID, NotificationTemplate.NEW_FOLLOWER, false, requestTokens(11L));
            Long withoutRequest = insertNotification(
                    TARGET_ID, NotificationTemplate.FOLLOW_REQUEST_RECEIVED, false, Map.of("requesterId", 11L));
            Long nonNumericRequest = insertNotification(
                    TARGET_ID, NotificationTemplate.FOLLOW_REQUEST_RECEIVED, false, Map.of("requestId", "x"));
            entityManager.flush();
            entityManager.clear();

            assertThat(notificationRepository.deleteFollowRequestReceivedNotifications(TARGET_ID, 11L))
                    .isEqualTo(2);

            assertThat(remainingIds())
                    .containsExactlyInAnyOrder(
                            laterRequestOfTheSamePerson, otherTarget, otherTemplate, withoutRequest, nonNumericRequest);
        }
    }

    @Nested
    class OncePerCause {

        private static final UUID CAUSE_ID = UUID.randomUUID();

        @Test
        void samePersonAndTemplateAgain_isRefused() {
            insertNotification(CAUSE_ID, TARGET_ID, NotificationTemplate.NEW_FOLLOWER, false, Map.of());
            insertNotification(CAUSE_ID, TARGET_ID, NotificationTemplate.FOLLOW_REQUEST_APPROVED, false, Map.of());
            insertNotification(CAUSE_ID, OTHER_TARGET_ID, NotificationTemplate.NEW_FOLLOWER, false, Map.of());
            entityManager.flush();

            insertNotification(CAUSE_ID, TARGET_ID, NotificationTemplate.NEW_FOLLOWER, false, Map.of());

            assertThatThrownBy(entityManager::flush).hasMessageContaining("notification_cause_uq");
        }
    }

    private static Map<String, Object> requestTokens(Long requestId) {
        return Map.of("requesterId", REQUESTER_ID, "requestId", requestId);
    }

    private Long insertNotification(
            Long userId, NotificationTemplate template, boolean read, Map<String, Object> tokenMap) {
        return insertNotification(UUID.randomUUID(), userId, template, read, tokenMap);
    }

    private Long insertNotification(
            UUID causeId, Long userId, NotificationTemplate template, boolean read, Map<String, Object> tokenMap) {
        Notification notification = new Notification();
        notification.setCauseId(causeId);
        notification.setUser(entityManager.getReference(PlaygroundUser.class, userId));
        notification.setTemplate(template);
        notification.setRead(read);
        notification.setTokenMap(tokenMap);
        entityManager.persist(notification);
        return notification.getId();
    }

    private List<Long> remainingIds() {
        return entityManager
                .createQuery("SELECT n.id FROM Notification n", Long.class)
                .getResultList();
    }

    private void insertUser(Long id, String username) {
        entityManager
                .createNativeQuery(
                        "INSERT INTO playground_user (id, keycloak_sub, username, first_name, last_name, locale) "
                                + "VALUES (:id, :keycloakSub, :username, :username, :username, 'en')")
                .setParameter("id", id)
                .setParameter("keycloakSub", "sub-" + id)
                .setParameter("username", username)
                .executeUpdate();
    }
}
