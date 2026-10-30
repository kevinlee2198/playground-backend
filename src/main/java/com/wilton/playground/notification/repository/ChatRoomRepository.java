package com.wilton.playground.notification.repository;

import com.wilton.playground.notification.domain.ChatRoom;
import java.time.Instant;
import java.util.Collection;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ChatRoomRepository extends JpaRepository<ChatRoom, Long>, JpaSpecificationExecutor<ChatRoom> {
    Window<ChatRoom> findByIdIn(Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);

    Window<ChatRoom> findByMembersId_UserId(Long userId, ScrollPosition position, Limit limit, Sort sort);

    /**
     * Sets {@code readOnlyAt} on a room that is not yet read-only. A bulk update, so the audit columns
     * ({@code lastModifiedDate}) stay untouched and the room keeps its place in members' chat lists.
     *
     * <p>{@code flushAutomatically} first flushes the caller's pending changes, then
     * {@code clearAutomatically} <b>detaches every entity loaded before the call</b>. Later changes to
     * those entities are not persisted and their lazy associations can no longer be loaded, so re-load
     * them. Call it only from a transaction of its own.
     *
     * @return rows updated: 0 when the room was already read-only
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update ChatRoom r set r.readOnlyAt = :at where r.id = :id and r.readOnlyAt is null")
    int markReadOnly(@Param("id") Long id, @Param("at") Instant at);
}
