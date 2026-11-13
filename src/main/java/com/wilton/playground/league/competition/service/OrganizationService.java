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

/**
 * CRUD for {@link Organization} plus admin-roster management. The Organization is the top-level
 * container for {@code League} aggregates; Org admins implicitly become league admins for every
 * League the Org owns (Cerbos derived role {@code org_admin}).
 *
 * <p>Organization membership for non-admins does not exist as a separate entity — regular
 * participation flows through League membership only (requirements §3.2).
 */
public interface OrganizationService {

    /**
     * Persist a new Organization, generate its slug, and insert an initial {@link
     * OrganizationAdmin} row for the creator. Emits {@code OrganizationCreatedEvent} and {@code
     * OrganizationAdminAddedEvent}.
     */
    Organization createOrganization(CreateOrganizationRequest request, PlaygroundPrincipal principal);

    /**
     * Update mutable fields (name/description/logo). Enforces {@code @Version} — stale writes
     * throw {@code StaleWriteException}. Refused with {@code OrganizationArchivedException} once
     * archived, after the update check and before the version check.
     */
    Organization updateOrganization(UpdateOrganizationRequest request, PlaygroundPrincipal principal);

    /**
     * Mark the Organization as archived. Sets {@code archivedAt = now}; emits {@code
     * OrganizationArchivedEvent}. Archived Orgs are filtered from discovery queries but remain
     * readable (their Leagues continue to enforce their own archive state separately).
     */
    Organization archiveOrganization(Long organizationId, PlaygroundPrincipal principal);

    /**
     * Add a user as an Organization admin. Direct-add path (userId present) creates the admin row
     * immediately; email path delegates to the Invitation flow (PR 4) — no admin row until accept.
     */
    Object addOrganizationAdmin(AddOrganizationAdminRequest request, PlaygroundPrincipal principal);

    /** Remove an admin. Enforces {@code LastAdminException} — cannot remove the sole admin. */
    OrganizationAdmin removeOrganizationAdmin(Long organizationId, Long userId, PlaygroundPrincipal principal);

    /** Self-initiated leave. Enforces {@code LastAdminException}. */
    OrganizationAdmin leaveOrganization(Long organizationId, PlaygroundPrincipal principal);

    /**
     * Resolve an Organization by its numeric id or slug, archived ones included. Returns empty for an
     * unknown id or slug.
     */
    Optional<Organization> resolveByIdOrSlug(String idOrSlug);

    /** Batch id lookup, archived organizations included. Unknown ids are omitted. */
    List<Organization> findAllByIds(Collection<Long> ids);

    /** Strict id lookup — throws {@code OrganizationNotFoundException} when absent. */
    Organization requireById(Long organizationId);

    /** Discovery — non-archived organizations, optionally filtered by name fragment. */
    Window<Organization> searchOrganizations(String nameContains, Scrollable scrollable);

    /** Organizations where the current principal has an active admin row. */
    Window<Organization> findMyOrganizations(PlaygroundPrincipal principal, Scrollable scrollable);

    /** Active admin roster for an Organization. */
    Window<OrganizationAdmin> findActiveAdmins(Long organizationId, Scrollable scrollable);
}
