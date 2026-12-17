package com.wilton.playground.notification.repository;

import com.wilton.playground.notification.domain.ChatMessage;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;

public interface ChatMessageRepository extends JpaRepository<ChatMessage, Long>, JpaSpecificationExecutor<ChatMessage> {
    Window<ChatMessage> findByRoom_Id(Long roomId, ScrollPosition position, Limit limit, Sort sort);

    Window<ChatMessage> findByIdIn(Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<ChatMessage> findWithLockById(Long id);
}
