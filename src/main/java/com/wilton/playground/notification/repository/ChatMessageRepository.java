package com.wilton.playground.notification.repository;

import com.wilton.playground.notification.domain.ChatMessage;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ChatMessageRepository extends JpaRepository<ChatMessage, Long> {}
