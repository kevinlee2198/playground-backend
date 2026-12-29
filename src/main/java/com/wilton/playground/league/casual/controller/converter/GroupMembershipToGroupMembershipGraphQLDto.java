package com.wilton.playground.league.casual.controller.converter;

import com.wilton.playground.league.casual.controller.dto.GroupMembershipGraphQLDto;
import com.wilton.playground.league.shared.domain.DepartureReason;
import com.wilton.playground.league.shared.domain.Membership;
import org.springframework.core.convert.converter.Converter;

public class GroupMembershipToGroupMembershipGraphQLDto implements Converter<Membership, GroupMembershipGraphQLDto> {

    @Override
    public GroupMembershipGraphQLDto convert(Membership source) {
        GroupMembershipGraphQLDto dto = new GroupMembershipGraphQLDto();
        dto.setId(source.getId());
        dto.setGroupId(source.getCommunityId());
        dto.setUserId(source.getUserId());
        dto.setRole(source.getRole());
        dto.setInvitedByUserId(source.getInvitedById());
        dto.setAcceptedAt(source.getJoinedAt());
        dto.setDepartedAt(source.getEndedAt());
        dto.setDepartureReason(DepartureReason.of(source));
        return dto;
    }
}
