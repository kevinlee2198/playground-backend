package com.wilton.playground.notification.repository;

import com.wilton.playground.notification.domain.ChatMessage;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ChatMessageRepository extends JpaRepository<ChatMessage, Long>, JpaSpecificationExecutor<ChatMessage> {
    Window<ChatMessage> findByRoom_Id(Long roomId, ScrollPosition position, Limit limit, Sort sort);

    Window<ChatMessage> findByIdIn(Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<ChatMessage> findWithLockById(Long id);

    @Query("select m.id from MediaChatMessage m where m.id in :ids and m.deletedDate is null")
    Set<Long> findLiveMediaMessageIds(@Param("ids") Collection<Long> ids);

    @Modifying(flushAutomatically = true)
    @Query("update ChatMessage m set m.createdDate = :date, m.lastModifiedDate = :date where m.id = :id")
    void setDates(@Param("id") Long id, @Param("date") Instant date);
}
