package com.wilton.playground.league.shared.controller;

import com.wilton.playground.league.casual.controller.dto.GroupGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeagueGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.OrganizationGraphQLDto;
import com.wilton.playground.resource.controller.dto.ResourceGraphQLDto;
import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.ResourceService;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.stereotype.Controller;

/**
 * The {@code logo} field of League, Group and Organization: the owner's current logo, one lookup per batch. The
 * parent DTO was already read-gated, so {@code logo} adds no check. {@code Owner.logo} needs no mapping of its own:
 * the interface field is served by the League and Group mappings, as the object type behind it is resolved.
 */
@Controller
public class LogoController {

    private final ResourceService resourceService;
    private final ConversionService conversionService;

    @Autowired
    public LogoController(ResourceService resourceService, ConversionService conversionService) {
        this.resourceService = resourceService;
        this.conversionService = conversionService;
    }

    @BatchMapping(typeName = "League", field = "logo")
    public Map<LeagueGraphQLDto, ResourceGraphQLDto> leagueLogo(List<LeagueGraphQLDto> leagues) {
        return resolveLogos(leagues, LeagueGraphQLDto::getId, UploadPurpose.LEAGUE_LOGO);
    }

    @BatchMapping(typeName = "Group", field = "logo")
    public Map<GroupGraphQLDto, ResourceGraphQLDto> groupLogo(List<GroupGraphQLDto> groups) {
        return resolveLogos(groups, GroupGraphQLDto::getId, UploadPurpose.GROUP_LOGO);
    }

    @BatchMapping(typeName = "Organization", field = "logo")
    public Map<OrganizationGraphQLDto, ResourceGraphQLDto> organizationLogo(List<OrganizationGraphQLDto> orgs) {
        return resolveLogos(orgs, OrganizationGraphQLDto::getId, UploadPurpose.ORGANIZATION_LOGO);
    }

    private <T> Map<T, ResourceGraphQLDto> resolveLogos(
            List<T> dtos, Function<T, Long> idExtractor, UploadPurpose purpose) {
        Set<Long> ownerIds = dtos.stream().map(idExtractor).collect(Collectors.toSet());
        Map<Long, ResourceMetadata> current = resourceService.getCurrentByOwners(purpose, ownerIds);

        Map<T, ResourceGraphQLDto> result = new HashMap<>();
        for (T dto : dtos) {
            ResourceMetadata resource = current.get(idExtractor.apply(dto));
            result.put(dto, resource != null ? conversionService.convert(resource, ResourceGraphQLDto.class) : null);
        }
        return result;
    }
}
