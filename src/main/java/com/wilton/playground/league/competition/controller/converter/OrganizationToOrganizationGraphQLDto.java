package com.wilton.playground.league.competition.controller.converter;

import com.wilton.playground.league.competition.controller.dto.OrganizationGraphQLDto;
import com.wilton.playground.league.competition.domain.Organization;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class OrganizationToOrganizationGraphQLDto implements Converter<Organization, OrganizationGraphQLDto> {

    @Override
    public @Nullable OrganizationGraphQLDto convert(Organization source) {
        OrganizationGraphQLDto dto = new OrganizationGraphQLDto();
        dto.setId(source.getId());
        dto.setSlug(source.getSlug());
        dto.setName(source.getName());
        dto.setDescription(source.getDescription());
        dto.setLogoResourceId(source.getLogoResourceId());
        dto.setArchivedAt(source.getArchivedAt());
        dto.setCreatedByUserId(source.getCreatedByUserId());
        dto.setVersion(source.getVersion());
        return dto;
    }
}
