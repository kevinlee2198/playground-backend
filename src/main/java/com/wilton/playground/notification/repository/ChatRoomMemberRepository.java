package com.wilton.playground.notification.repository;

import com.wilton.playground.notification.domain.ChatRoomMember;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ChatRoomMemberRepository extends JpaRepository<ChatRoomMember, Long> {
    Optional<ChatRoomMember> findByChatRoomIdAndUserId(Long chatRoomId, Long userId);

    Window<ChatRoomMember> findByChatRoomId(Long chatRoomId, ScrollPosition position, Limit limit, Sort sort);

    Window<ChatRoomMember> findAllByIdIn(Set<Long> ids, ScrollPosition position, Limit limit, Sort sort);

    List<ChatRoomMember> findByChatRoomIdIn(Set<Long> chatRoomIds);

    // Fetch-joins the room so callers get the concrete subtype, not a lazy proxy.
    @EntityGraph(attributePaths = "chatRoom")
    List<ChatRoomMember> findByChatRoomIdInAndUserId(Set<Long> chatRoomIds, Long userId);
}
