package com.wilton.playground.notification.repository;

import com.wilton.playground.notification.domain.DirectMessageChatRoom;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DirectMessageChatRoomRepository extends JpaRepository<DirectMessageChatRoom, Long> {
    List<DirectMessageChatRoom> findByMembersUserId(String userId);
}
