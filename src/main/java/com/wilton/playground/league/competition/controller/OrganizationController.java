package com.wilton.playground.league.competition.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.competition.controller.dto.AddOrganizationAdminInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.AddOrganizationAdminResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.ArchiveOrganizationResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.CreateOrganizationInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.CreateOrganizationResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeaveOrganizationResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.OrganizationAdminGraphQLDto;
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
import com.wilton.playground.league.competition.controller.dto.error.SlugUnavailableError;
import com.wilton.playground.league.competition.controller.dto.error.StaleWriteError;
import com.wilton.playground.league.competition.domain.Organization;
import com.wilton.playground.league.competition.domain.OrganizationAdmin;
import com.wilton.playground.league.competition.repository.OrganizationAdminRepository;
import com.wilton.playground.league.competition.service.OrganizationService;
import com.wilton.playground.league.competition.service.dto.AddOrganizationAdminRequest;
import com.wilton.playground.league.competition.service.dto.CreateOrganizationRequest;
import com.wilton.playground.league.competition.service.dto.UpdateOrganizationRequest;
import com.wilton.playground.league.exception.LastAdminException;
import com.wilton.playground.league.exception.OrganizationArchivedException;
import com.wilton.playground.league.exception.OrganizationNotFoundException;
import com.wilton.playground.league.exception.SlugUnavailableException;
import com.wilton.playground.league.exception.StaleWriteException;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class OrganizationController {

    private final OrganizationService organizationService;
    private final OrganizationAdminRepository organizationAdminRepository;
    private final PlaygroundUserService playgroundUserService;
    private final ConversionService conversionService;

    @Autowired
    public OrganizationController(
            OrganizationService organizationService,
            OrganizationAdminRepository organizationAdminRepository,
            PlaygroundUserService playgroundUserService,
            ConversionService conversionService) {
        this.organizationService = organizationService;
        this.organizationAdminRepository = organizationAdminRepository;
        this.playgroundUserService = playgroundUserService;
        this.conversionService = conversionService;
    }

    // ============================================================================
    // Queries (readable without authentication — Gap 14)
    // ============================================================================

    @QueryMapping
    public OrganizationGraphQLDto organization(@Argument String idOrSlug) {
        return organizationService.resolveByIdOrSlug(idOrSlug).map(this::toDto).orElse(null);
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

    // ============================================================================
    // Mutations
    // ============================================================================

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object createOrganization(
            @Argument CreateOrganizationInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Organization organization = organizationService.createOrganization(
                    conversionService.convert(input, CreateOrganizationRequest.class), principal);
            return new CreateOrganizationResponseGraphQLDto(toDto(organization));
        } catch (SlugUnavailableException e) {
            return new SlugUnavailableError(e.getMessage(), e.getSlug());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object updateOrganization(
            @Argument UpdateOrganizationInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Organization organization = organizationService.updateOrganization(
                    conversionService.convert(input, UpdateOrganizationRequest.class), principal);
            return new UpdateOrganizationResponseGraphQLDto(toDto(organization));
        } catch (OrganizationNotFoundException e) {
            return new OrganizationNotFoundError(e.getMessage(), input.organizationId());
        } catch (OrganizationArchivedException e) {
            return new OrganizationArchivedError(e.getMessage(), input.organizationId());
        } catch (AccessDeniedException e) {
            return new InsufficientOrganizationRoleError(e.getMessage(), input.organizationId());
        } catch (StaleWriteException e) {
            return new StaleWriteError(e.getMessage(), "Organization", input.organizationId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object archiveOrganization(
            @Argument Long organizationId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Organization organization = organizationService.archiveOrganization(organizationId, principal);
            return new ArchiveOrganizationResponseGraphQLDto(toDto(organization));
        } catch (OrganizationNotFoundException e) {
            return new OrganizationNotFoundError(e.getMessage(), organizationId);
        } catch (AccessDeniedException e) {
            return new InsufficientOrganizationRoleError(e.getMessage(), organizationId);
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object addOrganizationAdmin(
            @Argument AddOrganizationAdminInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            AddOrganizationAdminRequest request = new AddOrganizationAdminRequest(
                    input.organizationId(),
                    input.recipient() == null ? null : input.recipient().userId(),
                    input.recipient() == null ? null : input.recipient().email());
            Object result = organizationService.addOrganizationAdmin(request, principal);
            if (result instanceof OrganizationAdmin admin) {
                return new AddOrganizationAdminResponseGraphQLDto(toAdminDto(admin));
            }
            return new AddOrganizationAdminResponseGraphQLDto(null);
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
            OrganizationAdmin admin =
                    organizationService.removeOrganizationAdmin(input.organizationId(), input.userId(), principal);
            return new RemoveOrganizationAdminResponseGraphQLDto(toAdminDto(admin));
        } catch (OrganizationNotFoundException e) {
            return new OrganizationNotFoundError(e.getMessage(), input.organizationId());
        } catch (AccessDeniedException e) {
            return new InsufficientOrganizationRoleError(e.getMessage(), input.organizationId());
        } catch (LastAdminException e) {
            return new LastAdminError(e.getMessage(), input.organizationId(), null, null);
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object leaveOrganization(
            @Argument Long organizationId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            OrganizationAdmin admin = organizationService.leaveOrganization(organizationId, principal);
            return new LeaveOrganizationResponseGraphQLDto(toAdminDto(admin));
        } catch (OrganizationNotFoundException e) {
            return new OrganizationNotFoundError(e.getMessage(), organizationId);
        } catch (LastAdminException e) {
            return new LastAdminError(e.getMessage(), organizationId, null, null);
        }
    }

    // ============================================================================
    // Field resolvers
    // ============================================================================

    @SchemaMapping(typeName = "Organization", field = "admins")
    public Window<OrganizationAdminGraphQLDto> organizationAdmins(
            OrganizationGraphQLDto source, ScrollSubrange subrange) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Sort sort = Sort.by("id").ascending();
        return organizationService
                .findActiveAdmins(source.getId(), new Scrollable(position, limit, sort))
                .map(this::toAdminDto);
    }

    @BatchMapping(typeName = "Organization", field = "viewerIsAdmin")
    public Map<OrganizationGraphQLDto, Boolean> viewerIsAdmin(
            List<OrganizationGraphQLDto> sources,
            @org.springframework.graphql.data.method.annotation.ContextValue(required = false)
                    PlaygroundPrincipal principal) {
        Map<OrganizationGraphQLDto, Boolean> result = new HashMap<>();
        if (principal == null) {
            for (OrganizationGraphQLDto org : sources) {
                result.put(org, false);
            }
            return result;
        }
        Set<Long> orgIds = new HashSet<>();
        for (OrganizationGraphQLDto org : sources) {
            orgIds.add(org.getId());
        }
        List<OrganizationAdmin> admins =
                organizationAdminRepository.findByOrganizationIdInAndUserIdAndDepartedAtIsNull(orgIds, principal.id());
        Set<Long> adminOrgIds = new HashSet<>();
        for (OrganizationAdmin admin : admins) {
            adminOrgIds.add(admin.getOrganizationId());
        }
        for (OrganizationGraphQLDto org : sources) {
            result.put(org, adminOrgIds.contains(org.getId()));
        }
        return result;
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

    @BatchMapping(typeName = "OrganizationAdmin", field = "user")
    public Map<OrganizationAdminGraphQLDto, UserGraphQLDto> adminUser(
            List<OrganizationAdminGraphQLDto> sources,
            @org.springframework.graphql.data.method.annotation.ContextValue(required = false)
                    PlaygroundPrincipal principal) {
        return BatchUserResolver.resolveBatch(
                sources, OrganizationAdminGraphQLDto::getUserId, principal, playgroundUserService, conversionService);
    }

    @BatchMapping(typeName = "OrganizationAdmin", field = "invitedBy")
    public Map<OrganizationAdminGraphQLDto, UserGraphQLDto> adminInvitedBy(
            List<OrganizationAdminGraphQLDto> sources,
            @org.springframework.graphql.data.method.annotation.ContextValue(required = false)
                    PlaygroundPrincipal principal) {
        return BatchUserResolver.resolveBatch(
                sources,
                OrganizationAdminGraphQLDto::getInvitedByUserId,
                principal,
                playgroundUserService,
                conversionService);
    }

    // ============================================================================
    // Helpers
    // ============================================================================

    private OrganizationGraphQLDto toDto(Organization organization) {
        return conversionService.convert(organization, OrganizationGraphQLDto.class);
    }

    private OrganizationAdminGraphQLDto toAdminDto(OrganizationAdmin admin) {
        return conversionService.convert(admin, OrganizationAdminGraphQLDto.class);
    }
}
