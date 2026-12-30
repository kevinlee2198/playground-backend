package com.wilton.playground.notification.repository;

import com.wilton.playground.notification.domain.ChatMessage;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ChatMessageRepository extends JpaRepository<ChatMessage, Long> {
    Window<ChatMessage> findByRoom_Id(Long roomId, ScrollPosition position, Limit limit, Sort sort);

    List<ChatMessage> findByIdInAndRoom_Members_User_Id(Collection<Long> ids, Long userId);

    Optional<ChatMessage> findByIdAndRoom_Id(Long id, Long roomId);

    Optional<ChatMessage> findByCreatedByAndRequestIdAndRoom_IdAndRoom_Members_User_Id(
            Long createdBy, UUID requestId, Long roomId, Long userId);

    boolean existsByIdAndRoom_IdAndRoom_Members_User_Id(Long id, Long roomId, Long userId);

    @Query(value = """
            SELECT newest.*
            FROM chat_room room
            CROSS JOIN LATERAL (
                SELECT *
                FROM chat_message
                WHERE room_id = room.id
                ORDER BY created_date DESC, id DESC
                LIMIT 1
            ) newest
            WHERE room.id IN (:roomIds)
            """, nativeQuery = true)
    List<ChatMessage> findLastMessages(@Param("roomIds") Collection<Long> roomIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<ChatMessage> findWithLockById(Long id);

    @Lock(LockModeType.PESSIMISTIC_READ)
    Optional<ChatMessage> findWithShareLockById(Long id);

    @Query(value = """
            SELECT earlier.*
            FROM chat_message message
            JOIN chat_message earlier ON earlier.room_id = message.room_id
                AND (earlier.created_date, earlier.id) < (message.created_date, message.id)
            WHERE message.id = :id
              AND earlier.message_type <> 'SYSTEM'
              AND earlier.deleted_date IS NULL
            ORDER BY earlier.created_date DESC, earlier.id DESC
            LIMIT :count
            """, nativeQuery = true)
    List<ChatMessage> findWrittenBefore(@Param("id") Long id, @Param("count") int count);

    @Modifying(flushAutomatically = true)
    @Query("update ChatMessage m set m.createdDate = :date, m.lastModifiedDate = :date where m.id = :id")
    void setDates(@Param("id") Long id, @Param("date") Instant date);
}
