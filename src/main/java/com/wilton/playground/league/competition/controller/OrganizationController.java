package com.wilton.playground.league.competition.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.repository.UniqueIndexes;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.competition.controller.dto.AddOrganizationAdminInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.AddOrganizationAdminResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.ArchiveOrganizationResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.CreateOrganizationInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.CreateOrganizationResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.OrganizationFilterInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.OrganizationGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.RemoveOrganizationAdminInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.RemoveOrganizationAdminResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.UpdateOrganizationInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.UpdateOrganizationResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.error.InsufficientOrganizationRoleError;
import com.wilton.playground.league.competition.controller.dto.error.LastAdminError;
import com.wilton.playground.league.competition.controller.dto.error.OrganizationArchivedError;
import com.wilton.playground.league.competition.controller.dto.error.OrganizationNotFoundError;
import com.wilton.playground.league.competition.domain.Organization;
import com.wilton.playground.league.competition.service.OrganizationService;
import com.wilton.playground.league.competition.service.dto.CreateOrganizationRequest;
import com.wilton.playground.league.competition.service.dto.UpdateOrganizationRequest;
import com.wilton.playground.league.exception.LastAdminException;
import com.wilton.playground.league.exception.OrganizationArchivedException;
import com.wilton.playground.league.exception.OrganizationNotFoundException;
import com.wilton.playground.league.shared.controller.dto.MemberGraphQLDto;
import com.wilton.playground.league.shared.domain.Membership;
import com.wilton.playground.league.shared.service.Communities;
import com.wilton.playground.league.shared.service.MembershipService;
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
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
class OrganizationController {

    private final OrganizationService organizationService;
    private final MembershipService membershipService;
    private final PlaygroundUserService playgroundUserService;
    private final ConversionService conversionService;

    @Autowired
    OrganizationController(
            OrganizationService organizationService,
            MembershipService membershipService,
            PlaygroundUserService playgroundUserService,
            ConversionService conversionService) {
        this.organizationService = organizationService;
        this.membershipService = membershipService;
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

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object addOrganizationAdmin(
            @Argument AddOrganizationAdminInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        if (input.recipient() == null || input.recipient().userId() == null) {
            throw new UnsupportedOperationException("Email-based addOrganizationAdmin must go through sendInvitations");
        }
        try {
            Membership admin = membershipService.addOrganizationAdmin(
                    input.organizationId(), input.recipient().userId(), principal);
            return new AddOrganizationAdminResponseGraphQLDto(MemberGraphQLDto.of(admin));
        } catch (OrganizationNotFoundException e) {
            return new OrganizationNotFoundError(e.getMessage(), input.organizationId());
        } catch (OrganizationArchivedException e) {
            return new OrganizationArchivedError(e.getMessage(), input.organizationId());
        } catch (AccessDeniedException e) {
            return new InsufficientOrganizationRoleError(e.getMessage(), input.organizationId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object removeOrganizationAdmin(
            @Argument RemoveOrganizationAdminInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Membership admin =
                    membershipService.removeOrganizationAdmin(input.organizationId(), input.userId(), principal);
            return new RemoveOrganizationAdminResponseGraphQLDto(admin.getId());
        } catch (OrganizationNotFoundException e) {
            return new OrganizationNotFoundError(e.getMessage(), input.organizationId());
        } catch (AccessDeniedException e) {
            return new InsufficientOrganizationRoleError(e.getMessage(), input.organizationId());
        } catch (LastAdminException e) {
            return new LastAdminError(e.getMessage(), input.organizationId());
        }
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
