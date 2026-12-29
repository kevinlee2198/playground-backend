package com.wilton.playground.notification.domain;

import jakarta.persistence.Column;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;
import org.hibernate.annotations.DynamicUpdate;

/** The room of a league or a group: its members are those of the community, and it closes with it. */
@Entity
@DynamicUpdate
@DiscriminatorValue("COMMUNITY")
public class CommunityChatRoom extends ChatRoom {
    @Column(name = "community_id")
    private Long communityId;

    public Long getCommunityId() {
        return communityId;
    }

    public void setCommunityId(Long communityId) {
        this.communityId = communityId;
    }
}
