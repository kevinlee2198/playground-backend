package com.wilton.playground.league.competition.controller.converter;

import com.wilton.playground.league.competition.controller.dto.LeagueMembershipGraphQLDto;
import com.wilton.playground.league.competition.domain.LeagueMembership;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class LeagueMembershipToLeagueMembershipGraphQLDto
        implements Converter<LeagueMembership, LeagueMembershipGraphQLDto> {

    @Override
    public @Nullable LeagueMembershipGraphQLDto convert(LeagueMembership source) {
        LeagueMembershipGraphQLDto dto = new LeagueMembershipGraphQLDto();
        dto.setId(source.getId());
        dto.setLeagueId(source.getLeagueId());
        dto.setUserId(source.getUserId());
        dto.setRole(source.getRole());
        dto.setInvitedByUserId(source.getInvitedById());
        dto.setAcceptedAt(source.getAcceptedAt());
        dto.setDepartedAt(source.getDepartedAt());
        dto.setDepartureReason(source.getDepartureReason());
        return dto;
    }
}
