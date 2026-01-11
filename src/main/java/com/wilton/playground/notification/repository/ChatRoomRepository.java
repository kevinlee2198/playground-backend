package com.wilton.playground.notification.repository;

import com.wilton.playground.notification.domain.ChatRoom;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ChatRoomRepository extends JpaRepository<ChatRoom, Long> {
    Window<ChatRoom> findByMembersId_UserId(String userId, ScrollPosition position, Limit limit, Sort sort);
}
