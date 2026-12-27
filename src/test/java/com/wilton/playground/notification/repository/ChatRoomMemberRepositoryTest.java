package com.wilton.playground.notification.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.domain.DirectMessageChatRoom;
import com.wilton.playground.notification.domain.GroupChatRoom;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class ChatRoomMemberRepositoryTest extends AbstractDataJpaTest {

    private static final long VIEWER_ID = 91L;
    private static final long OTHER_ID = 92L;
    private static final long THIRD_ID = 93L;

    @Autowired
    private ChatRoomMemberRepository chatRoomMemberRepository;

    @Autowired
    private EntityManager entityManager;

    private long groupId;
    private long directMessageId;
    private long otherGroupId;

    @BeforeEach
    void setUp() {
        insertUser(VIEWER_ID);
        insertUser(OTHER_ID);
        insertUser(THIRD_ID);
        groupId = insertRoom("GROUP", "Group");
        directMessageId = insertRoom("DIRECT_MESSAGE", null);
        otherGroupId = insertRoom("GROUP", "Other");
        insertMember(groupId, VIEWER_ID);
        insertMember(groupId, OTHER_ID);
        insertMember(groupId, THIRD_ID);
        insertMember(directMessageId, VIEWER_ID);
        insertMember(directMessageId, OTHER_ID);
        insertMember(otherGroupId, OTHER_ID);
        entityManager.flush();
        entityManager.clear();
    }

    @Test
    void roomsWhereMember_onlyTheViewersRooms_asTheirOwnTypes_inOneStatement() {
        List<ChatRoomMember> memberships = inOneStatement(() -> chatRoomMemberRepository.findByChatRoom_IdInAndUser_Id(
                Set.of(groupId, directMessageId, otherGroupId), VIEWER_ID));

        assertThat(memberships)
                .extracting(ChatRoomMember::getChatRoom)
                .extracting(ChatRoom::getId)
                .containsExactlyInAnyOrder(groupId, directMessageId);
        assertThat(memberships)
                .<Class<?>>extracting(member -> member.getChatRoom().getClass())
                .containsExactlyInAnyOrder(GroupChatRoom.class, DirectMessageChatRoom.class);
    }

    @Test
    void userIdsOfARoom_onlyThatRoom_inOneStatement() {
        List<Long> userIds = inOneStatement(() -> chatRoomMemberRepository.findUserIdsByChatRoomId(groupId));

        assertThat(userIds).containsExactlyInAnyOrder(VIEWER_ID, OTHER_ID, THIRD_ID);
    }

    @Test
    void membership_trueOnlyForTheRoomsThePersonIsIn_inOneStatement() {
        assertThat(inOneStatement(() -> chatRoomMemberRepository.existsByChatRoom_IdAndUser_Id(groupId, VIEWER_ID)))
                .isTrue();
        assertThat(inOneStatement(
                        () -> chatRoomMemberRepository.existsByChatRoom_IdAndUser_Id(otherGroupId, VIEWER_ID)))
                .isFalse();
    }

    private <T> T inOneStatement(Supplier<T> query) {
        Statistics stats = entityManager
                .getEntityManagerFactory()
                .unwrap(SessionFactory.class)
                .getStatistics();
        boolean statsWereEnabled = stats.isStatisticsEnabled();
        stats.setStatisticsEnabled(true);
        stats.clear();
        try {
            T result = query.get();
            assertThat(stats.getPrepareStatementCount()).as("statements").isEqualTo(1);
            return result;
        } finally {
            stats.setStatisticsEnabled(statsWereEnabled);
        }
    }

    private void insertUser(long id) {
        entityManager
                .createNativeQuery("INSERT INTO playground_user (id, keycloak_sub, username, locale) "
                        + "VALUES (:id, :sub, :username, 'en')")
                .setParameter("id", id)
                .setParameter("sub", "chat-member-sub-" + id)
                .setParameter("username", "chatmember" + id)
                .executeUpdate();
    }

    private long insertRoom(String type, String name) {
        return ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO chat_room (name, room_type, last_message_date) VALUES (:name, :type, now()) RETURNING id")
                        .setParameter("name", name)
                        .setParameter("type", type)
                        .getSingleResult())
                .longValue();
    }

    private void insertMember(long roomId, long userId) {
        entityManager
                .createNativeQuery("INSERT INTO chat_room_member (chat_room_id, user_id, role, read_date) "
                        + "VALUES (:roomId, :userId, 'MEMBER', now())")
                .setParameter("roomId", roomId)
                .setParameter("userId", userId)
                .executeUpdate();
    }
}
