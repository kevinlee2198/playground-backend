package com.wilton.playground.notification.repository;

import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.domain.ChatRoomMemberId;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ChatRoomMemberRepository extends JpaRepository<ChatRoomMember, ChatRoomMemberId> {
    Window<ChatRoomMember> findByRoomId(Long roomId, ScrollPosition position, Limit limit, Sort sort);
}
