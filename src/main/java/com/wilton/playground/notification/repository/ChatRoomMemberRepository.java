package com.wilton.playground.notification.repository;

import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.domain.ChatRoomMemberId;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ChatRoomMemberRepository extends JpaRepository<ChatRoomMember, ChatRoomMemberId> {}
