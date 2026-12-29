package com.wilton.playground.notification.repository;

import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.domain.CommunityChatRoom;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

public interface ChatRoomRepository extends JpaRepository<ChatRoom, Long>, JpaSpecificationExecutor<ChatRoom> {
    Optional<ChatRoom> findByCreatedByAndRequestId(Long createdBy, UUID requestId);

    @Query("select r.id from CommunityChatRoom r where r.communityId = :communityId")
    Optional<Long> findIdByCommunityId(@Param("communityId") Long communityId);

    @Query("select r from CommunityChatRoom r where r.communityId in :communityIds"
            + " and exists (select m.id from ChatRoomMember m where m.chatRoom = r and m.user.id = :userId)")
    List<CommunityChatRoom> findOfCommunitiesWhereMember(
            @Param("communityIds") Set<Long> communityIds, @Param("userId") Long userId);

    /**
     * The date of the room's next line, at least one millisecond after every line that can be seen: clients compare
     * dates in milliseconds. The message being dated, {@code :messageId}, is left out.
     */
    String NEXT_MESSAGE_DATE = "GREATEST(clock_timestamp(), last_message_date + interval '1 millisecond',"
            + " (SELECT max(created_date) FROM chat_message WHERE room_id = :id AND id <> :messageId)"
            + " + interval '1 millisecond')";

    /**
     * Locks the room until the transaction ends, so that its lines are dated and its members change one transaction
     * at a time. Everybody else who changes the room waits until then, so take it as late as possible: the chat of a
     * league or group follows its members just before the commit. A statement of its own, before the date is read:
     * PostgreSQL reads the clock before it waits for a row that another transaction has only locked.
     * {@code FOR NO KEY UPDATE}, because every sender's message already holds {@code FOR KEY SHARE} on the room
     * through its foreign key, and two senders asking for {@code FOR UPDATE} would wait for each other.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    @Query(value = "SELECT id FROM chat_room WHERE id = :id FOR NO KEY UPDATE", nativeQuery = true)
    Long lock(@Param("id") Long id);

    /** Empty when the room is read-only. Call {@link #lock} first. */
    @Transactional(propagation = Propagation.MANDATORY)
    @Query(
            value = "UPDATE chat_room SET last_message_date = " + NEXT_MESSAGE_DATE
                    + " WHERE id = :id AND read_only_at IS NULL"
                    + " RETURNING old.last_message_date AS \"previous\", new.last_message_date AS \"current\"",
            nativeQuery = true)
    Optional<LastMessageDateRow> raiseLastMessageDate(@Param("id") Long id, @Param("messageId") Long messageId);

    /** The date for a line that nobody wrote, which leaves {@code last_message_date} alone. Call {@link #lock} first. */
    @Query(value = "SELECT " + NEXT_MESSAGE_DATE + " FROM chat_room WHERE id = :id", nativeQuery = true)
    Instant nextMessageDate(@Param("id") Long id, @Param("messageId") Long messageId);

    /**
     * Sets {@code readOnlyAt} on a room that is not yet read-only. A bulk update, so the audit columns
     * ({@code lastModifiedDate}) stay untouched.
     *
     * @return rows updated: 0 when the room was already read-only
     */
    @Modifying
    @Query("update ChatRoom r set r.readOnlyAt = :at where r.id = :id and r.readOnlyAt is null")
    int markReadOnly(@Param("id") Long id, @Param("at") Instant at);
}
