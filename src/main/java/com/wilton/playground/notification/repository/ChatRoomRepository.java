package com.wilton.playground.notification.repository;

import com.wilton.playground.notification.domain.ChatRoom;
import java.util.Collection;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface ChatRoomRepository extends JpaRepository<ChatRoom, Long>, JpaSpecificationExecutor<ChatRoom> {
    Window<ChatRoom> findByIdIn(Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);

    Window<ChatRoom> findByMembersId_UserId(String userId, ScrollPosition position, Limit limit, Sort sort);
}
