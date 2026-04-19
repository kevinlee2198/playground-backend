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
import java.util.Optional;

@Entity
@Table(name = "invitation")
public class Invitation extends AbstractAuditingEntity<Long> {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "invitation_seq_gen")
    @SequenceGenerator(name = "invitation_seq_gen", sequenceName = "invitation_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @NotNull
    @Column(name = "owner_type")
    @Enumerated(EnumType.STRING)
    private OwnerType ownerType;

    @NotNull
    @Column(name = "owner_id")
    private Long ownerId;

    @Column(name = "email")
    private String email;

    @Column(name = "invitee_user_id")
    private Long inviteeUserId;

    @NotNull
    @Column(name = "invited_by_id")
    private Long invitedById;

    @NotNull
    @Column(name = "role")
    @Enumerated(EnumType.STRING)
    private MembershipRole role;

    @NotNull
    @Column(name = "status")
    @Enumerated(EnumType.STRING)
    private InvitationStatus status = InvitationStatus.SENT;

    @NotNull
    @Column(name = "token")
    private String token;

    @NotNull
    @Column(name = "expires_at")
    private Instant expiresAt;

    @NotNull
    @Column(name = "sent_at")
    private Instant sentAt;

    @NotNull
    @Column(name = "last_event_at")
    private Instant lastEventAt;

    @Column(name = "accepted_by_user_id")
    private Long acceptedByUserId;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public OwnerType getOwnerType() {
        return ownerType;
    }

    public void setOwnerType(OwnerType ownerType) {
        this.ownerType = ownerType;
    }

    public Long getOwnerId() {
        return ownerId;
    }

    public void setOwnerId(Long ownerId) {
        this.ownerId = ownerId;
    }

    public Optional<String> getEmail() {
        return Optional.ofNullable(email);
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public Optional<Long> getInviteeUserId() {
        return Optional.ofNullable(inviteeUserId);
    }

    public void setInviteeUserId(Long inviteeUserId) {
        this.inviteeUserId = inviteeUserId;
    }

    public Long getInvitedById() {
        return invitedById;
    }

    public void setInvitedById(Long invitedById) {
        this.invitedById = invitedById;
    }

    public MembershipRole getRole() {
        return role;
    }

    public void setRole(MembershipRole role) {
        this.role = role;
    }

    public InvitationStatus getStatus() {
        return status;
    }

    public void setStatus(InvitationStatus status) {
        this.status = status;
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(Instant expiresAt) {
        this.expiresAt = expiresAt;
    }

    public Instant getSentAt() {
        return sentAt;
    }

    public void setSentAt(Instant sentAt) {
        this.sentAt = sentAt;
    }

    public Instant getLastEventAt() {
        return lastEventAt;
    }

    public void setLastEventAt(Instant lastEventAt) {
        this.lastEventAt = lastEventAt;
    }

    public Optional<Long> getAcceptedByUserId() {
        return Optional.ofNullable(acceptedByUserId);
    }

    public void setAcceptedByUserId(Long acceptedByUserId) {
        this.acceptedByUserId = acceptedByUserId;
    }
}
