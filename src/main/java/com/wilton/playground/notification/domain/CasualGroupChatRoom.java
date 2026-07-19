package com.wilton.playground.notification.domain;

import jakarta.persistence.Column;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;

/**
 * Chat room owned by a casual {@code league.Group}. Named to avoid collision with the pre-existing
 * generic {@link GroupChatRoom} (ad-hoc N-user chat) — see requirements §3.20.
 */
@Entity
@DiscriminatorValue("CASUAL_GROUP")
public class CasualGroupChatRoom extends ChatRoom {
    @Column(name = "group_id")
    private Long groupId;

    public Long getGroupId() {
        return groupId;
    }

    public void setGroupId(Long groupId) {
        this.groupId = groupId;
    }
}
