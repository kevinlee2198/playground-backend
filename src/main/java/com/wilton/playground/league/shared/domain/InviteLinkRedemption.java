package com.wilton.playground.league.shared.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;

@Entity
@Table(name = "invite_link_redemption")
@IdClass(InviteLinkRedemptionId.class)
public class InviteLinkRedemption {

    @Id
    @Column(name = "invite_link_id")
    private Long inviteLinkId;

    @Id
    @Column(name = "user_id")
    private Long userId;

    @NotNull
    @Column(name = "redeemed_at")
    private Instant redeemedAt = Instant.now();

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

    public Instant getRedeemedAt() {
        return redeemedAt;
    }

    public void setRedeemedAt(Instant redeemedAt) {
        this.redeemedAt = redeemedAt;
    }
}
