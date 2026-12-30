package com.wilton.playground.league.shared.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;

@Entity
@Table(name = "invitation")
public class Invitation extends AbstractAuditingEntity<Long> {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "invitation_seq_gen")
    @SequenceGenerator(name = "invitation_seq_gen", sequenceName = "invitation_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @NotNull
    @Column(name = "community_id", updatable = false)
    private Long communityId;

    @NotNull
    @Column(name = "invitee_user_id", updatable = false)
    private Long inviteeUserId;

    @NotNull
    @Column(name = "invited_by_id", updatable = false)
    private Long invitedById;

    @NotNull
    @Column(name = "status")
    @Enumerated(EnumType.STRING)
    private InvitationStatus status;

    @NotNull
    @Column(name = "sent_at", updatable = false)
    private Instant sentAt;

    @Column(name = "answered_at")
    private Instant answeredAt;

    protected Invitation() {}

    public Invitation(Long communityId, Long inviteeUserId, Long invitedById, Instant sentAt) {
        this.communityId = communityId;
        this.inviteeUserId = inviteeUserId;
        this.invitedById = invitedById;
        this.sentAt = sentAt;
        this.status = InvitationStatus.SENT;
    }

    public void accept(Instant answeredAt) {
        this.status = InvitationStatus.ACCEPTED;
        this.answeredAt = answeredAt;
    }

    public void decline(Instant answeredAt) {
        this.status = InvitationStatus.DECLINED;
        this.answeredAt = answeredAt;
    }

    public void revoke() {
        this.status = InvitationStatus.REVOKED;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getCommunityId() {
        return communityId;
    }

    public Long getInviteeUserId() {
        return inviteeUserId;
    }

    public Long getInvitedById() {
        return invitedById;
    }

    public InvitationStatus getStatus() {
        return status;
    }

    public Instant getSentAt() {
        return sentAt;
    }

    public Instant getAnsweredAt() {
        return answeredAt;
    }
}
