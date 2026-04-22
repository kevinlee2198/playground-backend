package com.wilton.playground.league.competition.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.competition.domain.Organization;
import com.wilton.playground.league.competition.domain.OrganizationAdmin;
import com.wilton.playground.league.competition.repository.OrganizationAdminRepository;
import com.wilton.playground.league.competition.repository.OrganizationRepository;
import com.wilton.playground.league.competition.service.dto.CreateOrganizationRequest;
import com.wilton.playground.league.exception.LastAdminException;
import com.wilton.playground.league.exception.OrganizationNotFoundException;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.service.SlugGenerationService;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class OrganizationServiceImplTest {

    private static final Long CREATOR_ID = 7L;

    @Mock
    private OrganizationRepository organizationRepository;

    @Mock
    private OrganizationAdminRepository organizationAdminRepository;

    @Mock
    private SlugGenerationService slugGenerationService;

    @Mock
    private LeaguePermissionContext permissionContext;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    private OrganizationServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new OrganizationServiceImpl(
                organizationRepository,
                organizationAdminRepository,
                slugGenerationService,
                permissionContext,
                eventPublisher);
        when(organizationRepository.save(any(Organization.class))).thenAnswer(inv -> {
            Organization org = inv.getArgument(0);
            if (org.getId() == null) {
                org.setId(100L);
            }
            return org;
        });
        when(organizationAdminRepository.save(any(OrganizationAdmin.class))).thenAnswer(inv -> inv.getArgument(0));
        when(slugGenerationService.generateSlug(any(), any(), any())).thenReturn("my-org");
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
            Organization result =
                    service.createOrganization(new CreateOrganizationRequest("My Org", null, null), principal());

            assertThat(result.getSlug()).isEqualTo("my-org");
            assertThat(result.getCreatedByUserId()).isEqualTo(CREATOR_ID);

            ArgumentCaptor<OrganizationAdmin> adminCaptor = ArgumentCaptor.forClass(OrganizationAdmin.class);
            verify(organizationAdminRepository).save(adminCaptor.capture());
            OrganizationAdmin admin = adminCaptor.getValue();
            assertThat(admin.getUserId()).isEqualTo(CREATOR_ID);
            assertThat(admin.getInvitedById()).isEqualTo(CREATOR_ID);
            assertThat(admin.getAcceptedAt()).isNotNull();
        }
    }

    @Nested
    class RemoveOrganizationAdmin {

        @Test
        void soleAdmin_throwsLastAdminException() {
            Organization org = new Organization();
            org.setId(1L);
            when(organizationRepository.findById(1L)).thenReturn(Optional.of(org));

            OrganizationAdmin existing = new OrganizationAdmin();
            existing.setOrganizationId(1L);
            existing.setUserId(42L);
            when(organizationAdminRepository.findByOrganizationIdAndUserIdAndDepartedAtIsNull(eq(1L), eq(42L)))
                    .thenReturn(Optional.of(existing));
            when(organizationAdminRepository.countByOrganizationIdAndDepartedAtIsNull(1L))
                    .thenReturn(1L);

            assertThatThrownBy(() -> service.removeOrganizationAdmin(1L, 42L, principal()))
                    .isInstanceOf(LastAdminException.class);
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
