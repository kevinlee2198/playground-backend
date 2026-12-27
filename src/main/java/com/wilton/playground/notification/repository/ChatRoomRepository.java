package com.wilton.playground.notification.repository;

import com.wilton.playground.notification.domain.ChatRoom;
import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ChatRoomRepository extends JpaRepository<ChatRoom, Long>, JpaSpecificationExecutor<ChatRoom> {
    /**
     * Sets {@code readOnlyAt} on a room that is not yet read-only. A bulk update, so the audit columns
     * ({@code lastModifiedDate}) stay untouched and the room keeps its place in members' chat lists.
     *
     * @return rows updated: 0 when the room was already read-only
     */
    @Modifying
    @Query("update ChatRoom r set r.readOnlyAt = :at where r.id = :id and r.readOnlyAt is null")
    int markReadOnly(@Param("id") Long id, @Param("at") Instant at);
}
