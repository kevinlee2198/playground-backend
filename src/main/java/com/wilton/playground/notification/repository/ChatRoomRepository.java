package com.wilton.playground.notification.repository;

import com.wilton.playground.notification.domain.ChatRoom;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ChatRoomRepository extends JpaRepository<ChatRoom, Long> {}
