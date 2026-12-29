package com.wilton.playground.league.competition.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.competition.domain.Organization;
import com.wilton.playground.league.competition.domain.OrganizationAdmin;
import com.wilton.playground.league.competition.service.dto.AddOrganizationAdminRequest;
import com.wilton.playground.league.competition.service.dto.CreateOrganizationRequest;
import com.wilton.playground.league.competition.service.dto.UpdateOrganizationRequest;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Window;

public interface OrganizationService {

    Organization createOrganization(CreateOrganizationRequest request, PlaygroundPrincipal principal);

    Optional<Organization> findCreatedOrganization(CreateOrganizationRequest request, PlaygroundPrincipal principal);

    Organization updateOrganization(UpdateOrganizationRequest request, PlaygroundPrincipal principal);

    Organization archiveOrganization(Long organizationId, PlaygroundPrincipal principal);

    Object addOrganizationAdmin(AddOrganizationAdminRequest request, PlaygroundPrincipal principal);

    OrganizationAdmin removeOrganizationAdmin(Long organizationId, Long userId, PlaygroundPrincipal principal);

    OrganizationAdmin leaveOrganization(Long organizationId, PlaygroundPrincipal principal);

    Optional<Organization> resolveByIdOrSlug(String idOrSlug);

    List<Organization> findAllByIds(Collection<Long> ids);

    Organization requireById(Long organizationId);

    Window<Organization> searchOrganizations(String nameContains, Scrollable scrollable);

    Window<Organization> findMyOrganizations(PlaygroundPrincipal principal, Scrollable scrollable);

    Window<OrganizationAdmin> findActiveAdmins(Long organizationId, Scrollable scrollable);
}
