package com.wilton.playground.league.casual.controller.converter;

import com.wilton.playground.league.casual.controller.dto.GroupMembershipGraphQLDto;
import com.wilton.playground.league.casual.domain.GroupMembership;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class GroupMembershipToGroupMembershipGraphQLDto
        implements Converter<GroupMembership, GroupMembershipGraphQLDto> {

    @Override
    public @Nullable GroupMembershipGraphQLDto convert(GroupMembership source) {
        GroupMembershipGraphQLDto dto = new GroupMembershipGraphQLDto();
        dto.setId(source.getId());
        dto.setGroupId(source.getGroupId());
        dto.setUserId(source.getUserId());
        dto.setRole(source.getRole());
        dto.setInvitedByUserId(source.getInvitedById());
        dto.setAcceptedAt(source.getAcceptedAt());
        dto.setDepartedAt(source.getDepartedAt());
        dto.setDepartureReason(source.getDepartureReason());
        return dto;
    }
}
