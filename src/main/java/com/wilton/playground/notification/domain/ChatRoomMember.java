package com.wilton.playground.notification.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import com.wilton.playground.common.notification.ChatRoomRole;
import com.wilton.playground.user.domain.PlaygroundUser;
import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;

@Entity
@Table(name = "chat_room_member")
public class ChatRoomMember extends AbstractAuditingEntity<ChatRoomMemberId> {
    @EmbeddedId
    private ChatRoomMemberId id;

    @ManyToOne(fetch = FetchType.LAZY)
    @MapsId("chatRoomId")
    private ChatRoom room;

    @ManyToOne(fetch = FetchType.LAZY)
    @MapsId("userId")
    private PlaygroundUser user;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column
    private ChatRoomRole role;

    public ChatRoomMemberId getId() {
        return null;
    }

    public void setId(ChatRoomMemberId id) {
        this.id = id;
    }

    public ChatRoom getRoom() {
        return room;
    }

    public void setRoom(ChatRoom room) {
        this.room = room;
    }

    public PlaygroundUser getUser() {
        return user;
    }

    public void setUser(PlaygroundUser user) {
        this.user = user;
    }

    public ChatRoomRole getRole() {
        return role;
    }

    public void setRole(ChatRoomRole role) {
        this.role = role;
    }
}
