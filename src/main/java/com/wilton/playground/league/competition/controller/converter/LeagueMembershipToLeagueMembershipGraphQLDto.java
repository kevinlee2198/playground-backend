package com.wilton.playground.league.competition.controller.converter;

import com.wilton.playground.league.competition.controller.dto.LeagueMembershipGraphQLDto;
import com.wilton.playground.league.shared.domain.DepartureReason;
import com.wilton.playground.league.shared.domain.Membership;
import org.springframework.core.convert.converter.Converter;

public class LeagueMembershipToLeagueMembershipGraphQLDto implements Converter<Membership, LeagueMembershipGraphQLDto> {

    @Override
    public LeagueMembershipGraphQLDto convert(Membership source) {
        LeagueMembershipGraphQLDto dto = new LeagueMembershipGraphQLDto();
        dto.setId(source.getId());
        dto.setLeagueId(source.getCommunityId());
        dto.setUserId(source.getUserId());
        dto.setRole(source.getRole());
        dto.setInvitedByUserId(source.getInvitedById());
        dto.setAcceptedAt(source.getJoinedAt());
        dto.setDepartedAt(source.getEndedAt());
        dto.setDepartureReason(DepartureReason.of(source));
        return dto;
    }
}
