package com.wilton.playground.league.casual.controller.dto;

import com.wilton.playground.common.api.HasUserGraphQLDto;
import com.wilton.playground.league.casual.domain.GroupRole;
import com.wilton.playground.league.shared.domain.DepartureReason;
import java.time.Instant;

public class GroupMembershipGraphQLDto implements HasUserGraphQLDto {
    private Long id;
    private Long groupId;
    private Long userId;
    private GroupRole role;
    private Long invitedByUserId;
    private Instant acceptedAt;
    private Instant departedAt;
    private DepartureReason departureReason;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getGroupId() {
        return groupId;
    }

    public void setGroupId(Long groupId) {
        this.groupId = groupId;
    }

    @Override
    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public GroupRole getRole() {
        return role;
    }

    public void setRole(GroupRole role) {
        this.role = role;
    }

    public Long getInvitedByUserId() {
        return invitedByUserId;
    }

    public void setInvitedByUserId(Long invitedByUserId) {
        this.invitedByUserId = invitedByUserId;
    }

    public Instant getAcceptedAt() {
        return acceptedAt;
    }

    public void setAcceptedAt(Instant acceptedAt) {
        this.acceptedAt = acceptedAt;
    }

    public Instant getDepartedAt() {
        return departedAt;
    }

    public void setDepartedAt(Instant departedAt) {
        this.departedAt = departedAt;
    }

    public DepartureReason getDepartureReason() {
        return departureReason;
    }

    public void setDepartureReason(DepartureReason departureReason) {
        this.departureReason = departureReason;
    }
}
