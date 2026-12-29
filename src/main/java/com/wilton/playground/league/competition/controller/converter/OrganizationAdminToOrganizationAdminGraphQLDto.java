package com.wilton.playground.league.competition.controller.converter;

import com.wilton.playground.league.competition.controller.dto.OrganizationAdminGraphQLDto;
import com.wilton.playground.league.shared.domain.Membership;
import org.springframework.core.convert.converter.Converter;

public class OrganizationAdminToOrganizationAdminGraphQLDto
        implements Converter<Membership, OrganizationAdminGraphQLDto> {

    @Override
    public OrganizationAdminGraphQLDto convert(Membership source) {
        OrganizationAdminGraphQLDto dto = new OrganizationAdminGraphQLDto();
        dto.setId(source.getId());
        dto.setOrganizationId(source.getCommunityId());
        dto.setUserId(source.getUserId());
        dto.setInvitedByUserId(source.getInvitedById());
        dto.setAcceptedAt(source.getJoinedAt());
        dto.setDepartedAt(source.getEndedAt());
        return dto;
    }
}
