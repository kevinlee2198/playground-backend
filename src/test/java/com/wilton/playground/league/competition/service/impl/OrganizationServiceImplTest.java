package com.wilton.playground.league.competition.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.league.competition.domain.Organization;
import com.wilton.playground.league.competition.repository.OrganizationRepository;
import com.wilton.playground.league.competition.service.dto.CreateOrganizationRequest;
import com.wilton.playground.league.competition.service.dto.UpdateOrganizationRequest;
import com.wilton.playground.league.exception.OrganizationArchivedException;
import com.wilton.playground.league.exception.OrganizationNotFoundException;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.repository.InvitationRepository;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.service.Communities;
import com.wilton.playground.league.shared.service.MembershipService;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class OrganizationServiceImplTest {

    private static final Long CREATOR_ID = 7L;

    @Mock
    private OrganizationRepository organizationRepository;

    @Mock
    private MembershipService membershipService;

    @Mock
    private InvitationRepository invitationRepository;

    @Mock
    private LeaguePermissionContext permissionContext;

    @Mock
    private Communities communities;

    private OrganizationServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new OrganizationServiceImpl(
                organizationRepository, membershipService, invitationRepository, permissionContext, communities);
        when(organizationRepository.save(any(Organization.class))).thenAnswer(inv -> inv.getArgument(0));
        when(organizationRepository.saveAndFlush(any(Organization.class))).thenAnswer(inv -> {
            Organization org = inv.getArgument(0);
            if (org.getId() == null) {
                org.setId(100L);
            }
            return org;
        });
        doNothing().when(permissionContext).assertAllowed(any(), any(), any());
    }

    private static PlaygroundPrincipal principal() {
        return new PlaygroundPrincipal(
                CREATOR_ID,
                "user7",
                "u7@example.com",
                "First",
                "Last",
                "User 7",
                Set.of(new SimpleGrantedAuthority("ROLE_USER")),
                Locale.US,
                new ConcurrentHashMap<>());
    }

    @Nested
    class CreateOrganization {

        @Test
        void seedsCreatorAsFirstAdmin() {
            Organization result = service.createOrganization(
                    new CreateOrganizationRequest(UUID.randomUUID(), "My Org", null), principal());

            assertThat(result.getCreatedByUserId()).isEqualTo(CREATOR_ID);
            verify(membershipService)
                    .join(CommunityKind.ORGANIZATION, 100L, CREATOR_ID, MembershipRole.ADMIN, CREATOR_ID);
        }
    }

    @Nested
    class UpdateOrganization {

        private static final Long ORG_ID = 5L;

        private Organization stubOrganization(Instant archivedAt) {
            Organization org = new Organization();
            org.setId(ORG_ID);
            org.setName("My Org");
            org.setCreatedByUserId(CREATOR_ID);
            org.setArchivedAt(archivedAt);
            when(organizationRepository.findById(ORG_ID)).thenReturn(Optional.of(org));
            return org;
        }

        @Test
        void archived_admin_throwsOrganizationArchived_afterUpdate_nothingSaved() {
            Organization org = stubOrganization(Instant.now());
            UpdateOrganizationRequest request = new UpdateOrganizationRequest(ORG_ID, "Renamed", null);

            assertThatThrownBy(() -> service.updateOrganization(request, principal()))
                    .isInstanceOf(OrganizationArchivedException.class)
                    .hasMessage("Organization 5 is archived");

            verify(permissionContext).assertAllowed(any(), any(), eq(PlaygroundResourceAction.UPDATE));
            verify(organizationRepository, never()).save(any());
            assertThat(org.getName()).isEqualTo("My Org");
        }

        @Test
        void archived_emptyPatch_throwsOrganizationArchived() {
            stubOrganization(Instant.now());
            UpdateOrganizationRequest request = new UpdateOrganizationRequest(ORG_ID, null, null);

            assertThatThrownBy(() -> service.updateOrganization(request, principal()))
                    .isInstanceOf(OrganizationArchivedException.class)
                    .hasMessage("Organization 5 is archived");
            verify(organizationRepository, never()).save(any());
        }

        @Test
        void archived_nonAdmin_throwsAccessDenied_notArchived() {
            stubOrganization(Instant.now());
            doThrow(new AccessDeniedException("not an org admin"))
                    .when(permissionContext)
                    .assertAllowed(any(), any(), eq(PlaygroundResourceAction.UPDATE));
            UpdateOrganizationRequest request = new UpdateOrganizationRequest(ORG_ID, "Renamed", null);

            assertThatThrownBy(() -> service.updateOrganization(request, principal()))
                    .isInstanceOf(AccessDeniedException.class);
            verify(organizationRepository, never()).save(any());
        }

        @Test
        void active_updatesProvidedFieldsOnly() {
            stubOrganization(null);
            UpdateOrganizationRequest request = new UpdateOrganizationRequest(ORG_ID, "Renamed", null);

            Organization result = service.updateOrganization(request, principal());

            assertThat(result.getName()).isEqualTo("Renamed");
            verify(organizationRepository).save(result);
        }
    }

    @Nested
    class ArchiveOrganization {

        @Test
        void archiveOrganization_usesSaveAndFlush() {
            Organization org = new Organization();
            org.setId(5L);
            when(organizationRepository.findById(5L)).thenReturn(Optional.of(org));

            Organization result = service.archiveOrganization(5L, principal());

            assertThat(result.getArchivedAt()).isNotNull();
            verify(organizationRepository).saveAndFlush(org);
            verify(organizationRepository, never()).save(any());
        }
    }

    @Nested
    class RequireById {

        @Test
        void missing_throwsOrgNotFound() {
            when(organizationRepository.findById(anyLong())).thenReturn(Optional.empty());
            assertThatThrownBy(() -> service.requireById(999L)).isInstanceOf(OrganizationNotFoundException.class);
        }
    }
}
