package com.wilton.playground.notification.repository;

import com.wilton.playground.notification.domain.DirectMessageChatRoom;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DirectMessageChatRoomRepository extends JpaRepository<DirectMessageChatRoom, Long> {
    Window<DirectMessageChatRoom> findByMembersUserId(String userId, ScrollPosition position, Limit limit, Sort sort);
}
