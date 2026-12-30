package com.wilton.playground.league.competition.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.repository.UniqueIndexes;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.competition.controller.dto.ArchiveOrganizationResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.CreateOrganizationInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.CreateOrganizationResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.OrganizationFilterInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.OrganizationGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.UpdateOrganizationInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.UpdateOrganizationResponseGraphQLDto;
import com.wilton.playground.league.competition.domain.Organization;
import com.wilton.playground.league.competition.service.OrganizationService;
import com.wilton.playground.league.competition.service.dto.CreateOrganizationRequest;
import com.wilton.playground.league.competition.service.dto.UpdateOrganizationRequest;
import com.wilton.playground.league.shared.service.Communities;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.service.PlaygroundUserService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
class OrganizationController {

    private final OrganizationService organizationService;
    private final PlaygroundUserService playgroundUserService;
    private final ConversionService conversionService;

    @Autowired
    OrganizationController(
            OrganizationService organizationService,
            PlaygroundUserService playgroundUserService,
            ConversionService conversionService) {
        this.organizationService = organizationService;
        this.playgroundUserService = playgroundUserService;
        this.conversionService = conversionService;
    }

    @QueryMapping
    public OrganizationGraphQLDto organization(@Argument Long id) {
        return organizationService.findById(id).map(this::toDto).orElse(null);
    }

    @QueryMapping
    public Window<OrganizationGraphQLDto> organizations(
            @Argument OrganizationFilterInputGraphQLDto filter, ScrollSubrange subrange) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Sort sort = Sort.by("id").descending();
        String nameContains = filter == null ? null : filter.nameContains();
        return organizationService
                .searchOrganizations(nameContains, new Scrollable(position, limit, sort))
                .map(this::toDto);
    }

    @PreAuthorize("isAuthenticated()")
    @QueryMapping
    public Window<OrganizationGraphQLDto> myOrganizations(
            ScrollSubrange subrange, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Sort sort = Sort.by("id").descending();
        return organizationService
                .findMyOrganizations(principal, new Scrollable(position, limit, sort))
                .map(this::toDto);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object createOrganization(
            @Argument @Valid CreateOrganizationInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        CreateOrganizationRequest request = conversionService.convert(input, CreateOrganizationRequest.class);
        Organization organization;
        try {
            organization = organizationService.createOrganization(request, principal);
        } catch (DataIntegrityViolationException e) {
            if (!UniqueIndexes.isViolated(Communities.REQUEST_INDEX, e)) {
                throw e;
            }
            organization = organizationService
                    .findCreatedOrganization(request, principal)
                    .orElseThrow(() -> e);
        }
        return new CreateOrganizationResponseGraphQLDto(toDto(organization));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object updateOrganization(
            @Argument UpdateOrganizationInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Organization organization = organizationService.updateOrganization(
                conversionService.convert(input, UpdateOrganizationRequest.class), principal);
        return new UpdateOrganizationResponseGraphQLDto(toDto(organization));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object archiveOrganization(
            @Argument Long organizationId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Organization organization = organizationService.archiveOrganization(organizationId, principal);
        return new ArchiveOrganizationResponseGraphQLDto(toDto(organization));
    }

    @BatchMapping(typeName = "Organization", field = "createdBy")
    public Map<OrganizationGraphQLDto, UserGraphQLDto> organizationCreatedBy(
            List<OrganizationGraphQLDto> sources,
            @org.springframework.graphql.data.method.annotation.ContextValue(required = false)
                    PlaygroundPrincipal principal) {
        return BatchUserResolver.resolveBatch(
                sources,
                OrganizationGraphQLDto::getCreatedByUserId,
                principal,
                playgroundUserService,
                conversionService);
    }

    private OrganizationGraphQLDto toDto(Organization organization) {
        return conversionService.convert(organization, OrganizationGraphQLDto.class);
    }
}
