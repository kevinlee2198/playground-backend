package com.wilton.playground.league.competition.controller.converter;

import com.wilton.playground.league.competition.controller.dto.OrganizationAdminGraphQLDto;
import com.wilton.playground.league.competition.domain.OrganizationAdmin;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class OrganizationAdminToOrganizationAdminGraphQLDto
        implements Converter<OrganizationAdmin, OrganizationAdminGraphQLDto> {

    @Override
    public @Nullable OrganizationAdminGraphQLDto convert(OrganizationAdmin source) {
        OrganizationAdminGraphQLDto dto = new OrganizationAdminGraphQLDto();
        dto.setId(source.getId());
        dto.setOrganizationId(source.getOrganizationId());
        dto.setUserId(source.getUserId());
        dto.setInvitedByUserId(source.getInvitedById());
        dto.setAcceptedAt(source.getAcceptedAt());
        dto.setDepartedAt(source.getDepartedAt());
        return dto;
    }
}
