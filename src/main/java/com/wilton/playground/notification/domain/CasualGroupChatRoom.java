package com.wilton.playground.notification.domain;

import jakarta.persistence.Column;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;
import org.hibernate.annotations.DynamicUpdate;

/**
 * Chat room owned by a casual {@code league.Group}. Named to avoid collision with the pre-existing
 * generic {@link GroupChatRoom} (ad-hoc N-user chat) — see requirements §3.20.
 */
// Message paths save the room only to bump lastModifiedDate; a full-row UPDATE would write a stale
// read_only_at (NULL) over a concurrent markReadOnly. Not inherited from the root, so set per subclass.
@Entity
@DynamicUpdate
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
