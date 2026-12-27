package com.wilton.playground.notification.repository;

import com.wilton.playground.notification.domain.ChatRoomMember;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ChatRoomMemberRepository extends JpaRepository<ChatRoomMember, Long> {
    Optional<ChatRoomMember> findByChatRoom_IdAndUser_Id(Long chatRoomId, Long userId);

    List<ChatRoomMember> findByChatRoom_IdAndUser_IdIn(Long chatRoomId, Set<Long> userIds);

    boolean existsByChatRoom_IdAndUser_Id(Long chatRoomId, Long userId);

    Window<ChatRoomMember> findByChatRoom_Id(Long chatRoomId, ScrollPosition position, Limit limit, Sort sort);

    List<ChatRoomMember> findByChatRoom_IdIn(Set<Long> chatRoomIds);

    @Query("SELECT m.user.id FROM ChatRoomMember m WHERE m.chatRoom.id = :chatRoomId")
    List<Long> findUserIdsByChatRoomId(Long chatRoomId);

    // Fetch-joins the room so callers get the concrete subtype, not a lazy proxy.
    @EntityGraph(attributePaths = "chatRoom")
    List<ChatRoomMember> findByChatRoom_IdInAndUser_Id(Set<Long> chatRoomIds, Long userId);

    @Query(
            "select m.chatRoom.id from ChatRoomMember m"
                    + " where m.chatRoom.id in :chatRoomIds and m.user.id = :userId and m.readDate < m.chatRoom.lastMessageDate")
    Set<Long> findUnreadRoomIds(@Param("chatRoomIds") Set<Long> chatRoomIds, @Param("userId") Long userId);

    @Query(
            "select count(m) from ChatRoomMember m where m.user.id = :userId and m.readDate < m.chatRoom.lastMessageDate")
    int countUnreadRooms(@Param("userId") Long userId);

    /**
     * Moves the person's position forward to the message. The date never leaves the database, which keeps it exact.
     *
     * @return rows updated: 0 when they had read that far, are not in the room, or it has no such message
     */
    @Modifying
    @Query(value = """
            UPDATE chat_room_member
            SET read_date = message.created_date
            FROM chat_message message
            WHERE message.id = :messageId
              AND message.room_id = :chatRoomId
              AND chat_room_member.chat_room_id = :chatRoomId
              AND chat_room_member.user_id = :userId
              AND chat_room_member.read_date < message.created_date
            """, nativeQuery = true)
    int readUpTo(
            @Param("chatRoomId") Long chatRoomId, @Param("messageId") Long messageId, @Param("userId") Long userId);

    /** Moves the sender's position to their own message, if they had read everything before it. */
    @Modifying
    @Query("update ChatRoomMember m set m.readDate = :current"
            + " where m.chatRoom.id = :chatRoomId and m.user.id = :userId and m.readDate >= :previous")
    void readOwnMessage(
            @Param("chatRoomId") Long chatRoomId,
            @Param("userId") Long userId,
            @Param("previous") Instant previous,
            @Param("current") Instant current);
}
