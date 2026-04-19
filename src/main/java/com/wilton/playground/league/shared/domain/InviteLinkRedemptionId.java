package com.wilton.playground.league.shared.domain;

import java.io.Serializable;
import java.util.Objects;

public class InviteLinkRedemptionId implements Serializable {

    private Long inviteLinkId;
    private Long userId;

    public InviteLinkRedemptionId() {}

    public InviteLinkRedemptionId(Long inviteLinkId, Long userId) {
        this.inviteLinkId = inviteLinkId;
        this.userId = userId;
    }

    public Long getInviteLinkId() {
        return inviteLinkId;
    }

    public void setInviteLinkId(Long inviteLinkId) {
        this.inviteLinkId = inviteLinkId;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof InviteLinkRedemptionId that)) return false;
        return Objects.equals(inviteLinkId, that.inviteLinkId) && Objects.equals(userId, that.userId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(inviteLinkId, userId);
    }
}
