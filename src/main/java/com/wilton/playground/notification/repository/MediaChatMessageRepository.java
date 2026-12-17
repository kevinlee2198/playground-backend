package com.wilton.playground.notification.repository;

import com.wilton.playground.notification.domain.MediaChatMessage;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MediaChatMessageRepository extends JpaRepository<MediaChatMessage, Long> {
    List<MediaChatMessage> findByIdInAndDeletedDateIsNotNull(Collection<Long> ids);
}
