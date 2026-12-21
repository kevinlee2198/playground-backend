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
import org.springframework.data.jpa.repository.Query;

public interface ChatRoomMemberRepository extends JpaRepository<ChatRoomMember, Long> {
    Optional<ChatRoomMember> findByChatRoom_IdAndUser_Id(Long chatRoomId, Long userId);

    boolean existsByChatRoom_IdAndUser_Id(Long chatRoomId, Long userId);

    Window<ChatRoomMember> findByChatRoom_Id(Long chatRoomId, ScrollPosition position, Limit limit, Sort sort);

    List<ChatRoomMember> findByChatRoom_IdIn(Set<Long> chatRoomIds);

    @Query("SELECT m.user.id FROM ChatRoomMember m WHERE m.chatRoom.id = :chatRoomId")
    List<Long> findUserIdsByChatRoomId(Long chatRoomId);

    // Fetch-joins the room so callers get the concrete subtype, not a lazy proxy.
    @EntityGraph(attributePaths = "chatRoom")
    List<ChatRoomMember> findByChatRoom_IdInAndUser_Id(Set<Long> chatRoomIds, Long userId);
}
