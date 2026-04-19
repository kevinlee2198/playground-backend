package com.wilton.playground.league.competition.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import com.wilton.playground.league.shared.domain.DepartureReason;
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
@Table(name = "organization_admin")
public class OrganizationAdmin extends AbstractAuditingEntity<Long> {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "organization_admin_seq_gen")
    @SequenceGenerator(
            name = "organization_admin_seq_gen",
            sequenceName = "organization_admin_seq",
            allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @NotNull
    @Column(name = "organization_id")
    private Long organizationId;

    @NotNull
    @Column(name = "user_id")
    private Long userId;

    @Column(name = "invited_by_id")
    private Long invitedById;

    @Column(name = "accepted_at")
    private Instant acceptedAt;

    @Column(name = "departed_at")
    private Instant departedAt;

    @Column(name = "departure_reason")
    @Enumerated(EnumType.STRING)
    private DepartureReason departureReason;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getOrganizationId() {
        return organizationId;
    }

    public void setOrganizationId(Long organizationId) {
        this.organizationId = organizationId;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public Optional<Long> getInvitedById() {
        return Optional.ofNullable(invitedById);
    }

    public void setInvitedById(Long invitedById) {
        this.invitedById = invitedById;
    }

    public Optional<Instant> getAcceptedAt() {
        return Optional.ofNullable(acceptedAt);
    }

    public void setAcceptedAt(Instant acceptedAt) {
        this.acceptedAt = acceptedAt;
    }

    public Optional<Instant> getDepartedAt() {
        return Optional.ofNullable(departedAt);
    }

    public void setDepartedAt(Instant departedAt) {
        this.departedAt = departedAt;
    }

    public Optional<DepartureReason> getDepartureReason() {
        return Optional.ofNullable(departureReason);
    }

    public void setDepartureReason(DepartureReason departureReason) {
        this.departureReason = departureReason;
    }
}
