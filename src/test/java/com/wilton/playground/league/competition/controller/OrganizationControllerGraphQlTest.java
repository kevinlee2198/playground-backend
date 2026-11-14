package com.wilton.playground.league.competition.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.league.competition.controller.dto.OrganizationGraphQLDto;
import com.wilton.playground.league.competition.domain.Organization;
import com.wilton.playground.league.competition.domain.OrganizationAdmin;
import com.wilton.playground.league.competition.repository.OrganizationAdminRepository;
import com.wilton.playground.league.competition.service.OrganizationService;
import com.wilton.playground.league.competition.service.dto.CreateOrganizationRequest;
import com.wilton.playground.league.exception.OrganizationArchivedException;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest(OrganizationController.class)
class OrganizationControllerGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private OrganizationService organizationService;

    @MockitoBean
    private OrganizationAdminRepository organizationAdminRepository;

    @MockitoBean
    private PlaygroundUserService playgroundUserService;

    @MockitoBean
    private ConversionService conversionService;

    private Organization buildOrganization(Long id, String slug) {
        Organization org = new Organization();
        org.setId(id);
        org.setSlug(slug);
        org.setName("Org " + id);
        org.setCreatedByUserId(1L);
        return org;
    }

    private void stubOrganizationConverter() {
        when(conversionService.convert(any(Organization.class), eq(OrganizationGraphQLDto.class)))
                .thenAnswer(a -> {
                    Organization src = a.getArgument(0);
                    OrganizationGraphQLDto dto = new OrganizationGraphQLDto();
                    dto.setId(src.getId());
                    dto.setSlug(src.getSlug());
                    dto.setName(src.getName());
                    dto.setCreatedByUserId(src.getCreatedByUserId());
                    return dto;
                });
    }

    private void stubCreateRequestConverter() {
        when(conversionService.convert(any(), eq(CreateOrganizationRequest.class)))
                .thenAnswer(a -> new CreateOrganizationRequest("My Org", null));
    }

    @Test
    void organizationQuery_resolvesBySlug_noAuthRequired() {
        // Anonymous read — no setAuthentication().
        stubOrganizationConverter();
        when(organizationService.resolveByIdOrSlug(anyString()))
                .thenReturn(Optional.of(buildOrganization(42L, "my-org")));

        graphQlTester
                .document("""
                        query { organization(idOrSlug: "my-org") { id slug name } }
                        """)
                .execute()
                .path("organization.id")
                .entity(String.class)
                .isEqualTo("42")
                .path("organization.slug")
                .entity(String.class)
                .isEqualTo("my-org");
    }

    @Test
    void organizationQuery_unknownSlug_returnsNull() {
        when(organizationService.resolveByIdOrSlug(anyString())).thenReturn(Optional.empty());

        graphQlTester.document("""
                        query { organization(idOrSlug: "missing") { id } }
                        """).execute().path("organization").valueIsNull();
    }

    @Test
    void createOrganization_success_returnsCreateOrganizationResponse() {
        PlaygroundPrincipal principal = TestConstants.principal1();
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());
        stubOrganizationConverter();
        stubCreateRequestConverter();

        when(organizationService.createOrganization(
                        any(CreateOrganizationRequest.class), any(PlaygroundPrincipal.class)))
                .thenReturn(buildOrganization(1L, "my-org"));

        graphQlTester
                .document("""
                        mutation { createOrganization(input: { name: "My Org" }) {
                          __typename
                          ... on CreateOrganizationResponse { organization { id slug } }
                        } }
                        """)
                .execute()
                .path("createOrganization.__typename")
                .entity(String.class)
                .isEqualTo("CreateOrganizationResponse")
                .path("createOrganization.organization.slug")
                .entity(String.class)
                .isEqualTo("my-org");
    }

    @Test
    void updateOrganization_archived_returnsOrganizationArchivedError() {
        PlaygroundPrincipal principal = TestConstants.principal1();
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());
        when(organizationService.updateOrganization(any(), any())).thenThrow(new OrganizationArchivedException(7L));

        graphQlTester
                .document("""
                        mutation { updateOrganization(input: { organizationId: "5", name: "Renamed" }) {
                          __typename
                          ... on OrganizationArchivedError { message organizationId }
                        } }
                        """)
                .execute()
                .path("updateOrganization.__typename")
                .entity(String.class)
                .isEqualTo("OrganizationArchivedError")
                .path("updateOrganization.organizationId")
                .entity(String.class)
                .isEqualTo("5")
                .path("updateOrganization.message")
                .entity(String.class)
                .isEqualTo("Organization 7 is archived");
    }

    @Test
    void addOrganizationAdmin_archived_returnsOrganizationArchivedError_echoingInputId() {
        PlaygroundPrincipal principal = TestConstants.principal1();
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());
        when(organizationService.addOrganizationAdmin(any(), any())).thenThrow(new OrganizationArchivedException(7L));

        graphQlTester
                .document("""
                        mutation { addOrganizationAdmin(input: { organizationId: "5", recipient: { userId: "500" } }) {
                          __typename
                          ... on OrganizationArchivedError { message organizationId }
                        } }
                        """)
                .execute()
                .path("addOrganizationAdmin.__typename")
                .entity(String.class)
                .isEqualTo("OrganizationArchivedError")
                .path("addOrganizationAdmin.organizationId")
                .entity(String.class)
                .isEqualTo("5")
                .path("addOrganizationAdmin.message")
                .entity(String.class)
                .isEqualTo("Organization 7 is archived");
    }

    @Test
    void viewerIsAdmin_batchMapping_returnsTrueForAdminOrg() {
        PlaygroundPrincipal principal = TestConstants.principal1();
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());
        stubOrganizationConverter();

        Organization org = buildOrganization(5L, "my-org");
        when(organizationService.resolveByIdOrSlug(anyString())).thenReturn(Optional.of(org));

        OrganizationAdmin adminRow = new OrganizationAdmin();
        adminRow.setOrganizationId(5L);
        adminRow.setUserId(principal.id());
        when(organizationAdminRepository.findByOrganizationIdInAndUserIdAndDepartedAtIsNull(any(), eq(principal.id())))
                .thenReturn(List.of(adminRow));

        graphQlTester
                .document("""
                        query { organization(idOrSlug: "my-org") { id viewerIsAdmin } }
                        """)
                .execute()
                .path("organization.viewerIsAdmin")
                .entity(Boolean.class)
                .isEqualTo(true);
    }

    @Test
    void viewerIsAdmin_anonymousCaller_returnsFalse() {
        stubOrganizationConverter();

        Organization org = buildOrganization(5L, "my-org");
        when(organizationService.resolveByIdOrSlug(anyString())).thenReturn(Optional.of(org));

        graphQlTester
                .document("""
                        query { organization(idOrSlug: "my-org") { id viewerIsAdmin } }
                        """)
                .execute()
                .path("organization.viewerIsAdmin")
                .entity(Boolean.class)
                .isEqualTo(false);
    }
}
