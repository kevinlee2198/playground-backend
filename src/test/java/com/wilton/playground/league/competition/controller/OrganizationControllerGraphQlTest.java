package com.wilton.playground.league.competition.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.league.competition.controller.dto.OrganizationGraphQLDto;
import com.wilton.playground.league.competition.domain.Organization;
import com.wilton.playground.league.competition.service.OrganizationService;
import com.wilton.playground.league.competition.service.dto.CreateOrganizationRequest;
import com.wilton.playground.league.exception.OrganizationArchivedException;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.service.MembershipService;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest(OrganizationController.class)
class OrganizationControllerGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private OrganizationService organizationService;

    @MockitoBean
    private MembershipService membershipService;

    @MockitoBean
    private PlaygroundUserService playgroundUserService;

    @MockitoBean
    private ConversionService conversionService;

    private Organization buildOrganization(Long id) {
        Organization org = new Organization();
        org.setId(id);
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
                    dto.setName(src.getName());
                    dto.setCreatedByUserId(src.getCreatedByUserId());
                    return dto;
                });
    }

    private void stubCreateRequestConverter() {
        when(conversionService.convert(any(), eq(CreateOrganizationRequest.class)))
                .thenAnswer(a -> new CreateOrganizationRequest(UUID.randomUUID(), "My Org", null));
    }

    @Test
    void organizationQuery_noAuthRequired() {
        stubOrganizationConverter();
        when(organizationService.findById(42L)).thenReturn(Optional.of(buildOrganization(42L)));

        graphQlTester
                .document("""
                        query { organization(id: "42") { id name } }
                        """)
                .execute()
                .path("organization.id")
                .entity(String.class)
                .isEqualTo("42")
                .path("organization.name")
                .entity(String.class)
                .isEqualTo("Org 42");
    }

    @Test
    void organizationQuery_unknown_returnsNull() {
        when(organizationService.findById(anyLong())).thenReturn(Optional.empty());

        graphQlTester.document("""
                        query { organization(id: "404") { id } }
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
                .thenReturn(buildOrganization(1L));

        graphQlTester
                .document("""
                        mutation { createOrganization(input: {
                          requestId: "7b0c1a52-3f0e-4a57-9d6e-2f1f4f6f0a11", name: "My Org"
                        }) {
                          __typename
                          ... on CreateOrganizationResponse { organization { id } }
                        } }
                        """)
                .execute()
                .path("createOrganization.__typename")
                .entity(String.class)
                .isEqualTo("CreateOrganizationResponse")
                .path("createOrganization.organization.id")
                .entity(String.class)
                .isEqualTo("1");
    }

    @Test
    void addOrganizationAdmin_archived_returnsOrganizationArchivedError_echoingInputId() {
        PlaygroundPrincipal principal = TestConstants.principal1();
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());
        when(membershipService.add(CommunityKind.ORGANIZATION, 5L, 500L, MembershipRole.ADMIN, principal))
                .thenThrow(new OrganizationArchivedException(7L));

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
}
