package com.wilton.playground.league.shared.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.InvalidInputException;
import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.InsufficientGroupRoleException;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.exception.InviteLinkExhaustedException;
import com.wilton.playground.league.exception.InviteLinkExpiredException;
import com.wilton.playground.league.exception.InviteLinkNotFoundException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.RateLimitException;
import com.wilton.playground.league.shared.controller.dto.InviteLinkGraphQLDto;
import com.wilton.playground.league.shared.domain.InviteLink;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.service.InviteLinkService;
import com.wilton.playground.league.shared.service.dto.CreateInviteLinkRequest;
import com.wilton.playground.league.shared.service.dto.CreateInviteLinkResult;
import com.wilton.playground.league.shared.service.dto.RedeemInviteLinkResult;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.convert.ConversionService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest(InviteLinkController.class)
class InviteLinkControllerGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private InviteLinkService inviteLinkService;

    @MockitoBean
    private ConversionService conversionService;

    private InviteLink buildLink(Long id) {
        InviteLink link = new InviteLink();
        link.setId(id);
        link.setOwnerType(OwnerType.LEAGUE);
        link.setOwnerId(10L);
        link.setCreatedById(1L);
        link.setToken("token-" + id);
        link.setRole(MembershipRole.MEMBER);
        link.setMaxUses(3);
        link.setUsesRemaining(3);
        link.setCreatedDate(Instant.parse("2026-04-01T00:00:00Z"));
        return link;
    }

    private void stubLinkConverter() {
        when(conversionService.convert(any(InviteLink.class), eq(InviteLinkGraphQLDto.class)))
                .thenAnswer(a -> {
                    InviteLink link = a.getArgument(0);
                    return new InviteLinkGraphQLDto(
                            link.getId(),
                            link.getOwnerType(),
                            link.getOwnerId(),
                            link.getCreatedById(),
                            "…"
                                    + link.getToken()
                                            .substring(
                                                    Math.max(0, link.getToken().length() - 6)),
                            link.getRole(),
                            link.getMaxUses(),
                            link.getUsesRemaining(),
                            link.getExpiresAt(),
                            link.getRevokedAt(),
                            link.getRevokedById(),
                            link.getCreatedDate());
                });
    }

    // =========================================================================
    // createInviteLink
    // =========================================================================

    @Test
    void createInviteLink_success_returnsCreateInviteLinkResponse() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());
        stubLinkConverter();

        when(conversionService.convert(any(), eq(CreateInviteLinkRequest.class)))
                .thenAnswer(a -> new CreateInviteLinkRequest(OwnerType.LEAGUE, 10L, 5, null));

        InviteLink link = buildLink(7L);
        link.setMaxUses(5);
        link.setUsesRemaining(5);
        when(inviteLinkService.createInviteLink(any(CreateInviteLinkRequest.class), any(PlaygroundPrincipal.class)))
                .thenReturn(new CreateInviteLinkResult(link, "plaintext-token-abc"));

        graphQlTester
                .document("""
                        mutation {
                          createInviteLink(input: {
                            owner: { leagueId: 10 },
                            maxUses: 5
                          }) {
                            __typename
                            ... on CreateInviteLinkResponse {
                              token
                              inviteLink { id maxUses usesRemaining }
                            }
                          }
                        }
                        """)
                .execute()
                .path("createInviteLink.__typename")
                .entity(String.class)
                .isEqualTo("CreateInviteLinkResponse")
                .path("createInviteLink.token")
                .entity(String.class)
                .isEqualTo("plaintext-token-abc")
                .path("createInviteLink.inviteLink.id")
                .entity(String.class)
                .isEqualTo("7")
                .path("createInviteLink.inviteLink.maxUses")
                .entity(Integer.class)
                .isEqualTo(5);
    }

    // =========================================================================
    // revokeInviteLink
    // =========================================================================

    @Test
    void revokeInviteLink_success_returnsRevokeResponse() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());
        stubLinkConverter();

        InviteLink link = buildLink(7L);
        link.setRevokedAt(Instant.parse("2026-04-02T00:00:00Z"));
        link.setRevokedById(1L);
        when(inviteLinkService.revokeInviteLink(eq(7L), any(PlaygroundPrincipal.class)))
                .thenReturn(link);

        graphQlTester
                .document("""
                        mutation {
                          revokeInviteLink(linkId: 7) {
                            __typename
                            ... on RevokeInviteLinkResponse {
                              inviteLink { id }
                            }
                          }
                        }
                        """)
                .execute()
                .path("revokeInviteLink.__typename")
                .entity(String.class)
                .isEqualTo("RevokeInviteLinkResponse")
                .path("revokeInviteLink.inviteLink.id")
                .entity(String.class)
                .isEqualTo("7");
    }

    @Test
    void revokeInviteLink_notFound_returnsInviteLinkNotFoundError() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());

        doThrow(InviteLinkNotFoundException.byId(99L))
                .when(inviteLinkService)
                .revokeInviteLink(eq(99L), any(PlaygroundPrincipal.class));

        graphQlTester
                .document("""
                        mutation {
                          revokeInviteLink(linkId: 99) {
                            __typename
                          }
                        }
                        """)
                .execute()
                .path("revokeInviteLink.__typename")
                .entity(String.class)
                .isEqualTo("InviteLinkNotFoundError");
    }

    // =========================================================================
    // redeemInviteLink
    // =========================================================================

    @Test
    void redeemInviteLink_success_returnsRedeemResponse() {
        var principal = TestConstants.principal(42L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());
        stubLinkConverter();

        InviteLink link = buildLink(7L);
        link.setUsesRemaining(2);
        when(inviteLinkService.redeemInviteLink(eq("tok"), any(PlaygroundPrincipal.class)))
                .thenReturn(new RedeemInviteLinkResult(link, false));

        graphQlTester
                .document("""
                        mutation {
                          redeemInviteLink(input: { token: "tok" }) {
                            __typename
                            ... on RedeemInviteLinkResponse {
                              alreadyMember
                              inviteLink { id usesRemaining }
                            }
                          }
                        }
                        """)
                .execute()
                .path("redeemInviteLink.__typename")
                .entity(String.class)
                .isEqualTo("RedeemInviteLinkResponse")
                .path("redeemInviteLink.alreadyMember")
                .entity(Boolean.class)
                .isEqualTo(false)
                .path("redeemInviteLink.inviteLink.usesRemaining")
                .entity(Integer.class)
                .isEqualTo(2);
    }

    @Test
    void redeemInviteLink_exhausted_returnsExhaustedError() {
        var principal = TestConstants.principal(42L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());

        doThrow(new InviteLinkExhaustedException(7L))
                .when(inviteLinkService)
                .redeemInviteLink(eq("tok"), any(PlaygroundPrincipal.class));

        graphQlTester
                .document("""
                        mutation {
                          redeemInviteLink(input: { token: "tok" }) {
                            __typename
                            ... on InviteLinkExhaustedError {
                              linkId
                            }
                          }
                        }
                        """)
                .execute()
                .path("redeemInviteLink.__typename")
                .entity(String.class)
                .isEqualTo("InviteLinkExhaustedError")
                .path("redeemInviteLink.linkId")
                .entity(String.class)
                .isEqualTo("7");
    }

    private static final String CREATE_INVITE_LINK = """
            mutation {
              createInviteLink(input: { owner: { leagueId: 10 }, maxUses: 5 }) {
                __typename
                ... on RateLimitError { retryAfterSeconds }
                ... on InvalidInputError { field code message }
                ... on InsufficientGroupRoleError { groupId }
              }
            }
            """;

    private void stubCreateThrowing(RuntimeException exception) {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());
        when(conversionService.convert(any(), eq(CreateInviteLinkRequest.class)))
                .thenAnswer(a -> new CreateInviteLinkRequest(OwnerType.LEAGUE, 10L, 5, null));
        doThrow(exception)
                .when(inviteLinkService)
                .createInviteLink(any(CreateInviteLinkRequest.class), any(PlaygroundPrincipal.class));
    }

    @Test
    void createInviteLink_rateLimited_returnsRateLimitError() {
        stubCreateThrowing(new RateLimitException("Rate limit exceeded for createInviteLink", 2_500_000_000L));

        graphQlTester
                .document(CREATE_INVITE_LINK)
                .execute()
                .path("createInviteLink.__typename")
                .entity(String.class)
                .isEqualTo("RateLimitError")
                .path("createInviteLink.retryAfterSeconds")
                .entity(Integer.class)
                .isEqualTo(3);
    }

    @Test
    void createInviteLink_nonPositiveMaxUses_returnsInvalidInput() {
        stubCreateThrowing(new InvalidInputException("maxUses", "MUST_BE_POSITIVE"));

        graphQlTester
                .document(CREATE_INVITE_LINK)
                .execute()
                .path("createInviteLink.__typename")
                .entity(String.class)
                .isEqualTo("InvalidInputError")
                .path("createInviteLink.field")
                .entity(String.class)
                .isEqualTo("maxUses")
                .path("createInviteLink.code")
                .entity(String.class)
                .isEqualTo("MUST_BE_POSITIVE");
    }

    @Test
    void createInviteLink_pastExpiry_returnsInvalidInput() {
        stubCreateThrowing(new InvalidInputException("expiresAt", "MUST_BE_FUTURE"));

        graphQlTester
                .document(CREATE_INVITE_LINK)
                .execute()
                .path("createInviteLink.field")
                .entity(String.class)
                .isEqualTo("expiresAt")
                .path("createInviteLink.code")
                .entity(String.class)
                .isEqualTo("MUST_BE_FUTURE");
    }

    @Test
    void createInviteLink_groupRoleDenied_returnsInsufficientGroupRole() {
        stubCreateThrowing(new InsufficientGroupRoleException(10L, "GROUP_ADMIN"));

        graphQlTester
                .document(CREATE_INVITE_LINK)
                .execute()
                .path("createInviteLink.__typename")
                .entity(String.class)
                .isEqualTo("InsufficientGroupRoleError")
                .path("createInviteLink.groupId")
                .entity(String.class)
                .isEqualTo("10");
    }

    /** Create echoes the INPUT owner id, not the id inside the exception. */
    @Test
    void createInviteLink_leagueArchived_echoesInputLeagueId() {
        stubCreateThrowing(new LeagueArchivedException(999L));

        graphQlTester
                .document("""
                        mutation {
                          createInviteLink(input: { owner: { leagueId: 10 }, maxUses: 5 }) {
                            __typename
                            ... on LeagueArchivedError { message leagueId }
                          }
                        }
                        """)
                .execute()
                .path("createInviteLink.__typename")
                .entity(String.class)
                .isEqualTo("LeagueArchivedError")
                .path("createInviteLink.leagueId")
                .entity(String.class)
                .isEqualTo("10")
                .path("createInviteLink.message")
                .entity(String.class)
                .isEqualTo("League 999 is archived");
    }

    @Test
    void createInviteLink_groupArchived_echoesInputGroupId() {
        stubCreateThrowing(new GroupArchivedException(999L));

        graphQlTester
                .document("""
                        mutation {
                          createInviteLink(input: { owner: { groupId: 11 }, maxUses: 5 }) {
                            __typename
                            ... on GroupArchivedError { groupId }
                          }
                        }
                        """)
                .execute()
                .path("createInviteLink.__typename")
                .entity(String.class)
                .isEqualTo("GroupArchivedError")
                .path("createInviteLink.groupId")
                .entity(String.class)
                .isEqualTo("11");
    }

    @Test
    void revokeInviteLink_leagueRoleDenied_returnsInsufficientLeagueRole() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());
        doThrow(new InsufficientLeagueRoleException(10L, "LEAGUE_ADMIN"))
                .when(inviteLinkService)
                .revokeInviteLink(eq(7L), any(PlaygroundPrincipal.class));

        graphQlTester
                .document("""
                        mutation {
                          revokeInviteLink(linkId: 7) {
                            __typename
                            ... on InsufficientLeagueRoleError { leagueId }
                          }
                        }
                        """)
                .execute()
                .path("revokeInviteLink.__typename")
                .entity(String.class)
                .isEqualTo("InsufficientLeagueRoleError")
                .path("revokeInviteLink.leagueId")
                .entity(String.class)
                .isEqualTo("10");
    }

    @Test
    void createInviteLink_cerbosDenial_returnsForbiddenGraphQLError() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());

        when(conversionService.convert(any(), eq(CreateInviteLinkRequest.class)))
                .thenAnswer(a -> new CreateInviteLinkRequest(OwnerType.LEAGUE, 10L, 5, null));
        doThrow(new org.springframework.security.access.AccessDeniedException("denied"))
                .when(inviteLinkService)
                .createInviteLink(any(CreateInviteLinkRequest.class), any(PlaygroundPrincipal.class));

        graphQlTester
                .document("""
                        mutation {
                          createInviteLink(input: {
                            owner: { leagueId: 10 },
                            maxUses: 5
                          }) {
                            __typename
                          }
                        }
                        """)
                .execute()
                .errors()
                .expect(error -> error.getErrorType() != null
                        && "FORBIDDEN".equals(error.getErrorType().toString()));
    }

    @Test
    void redeemInviteLink_expired_returnsExpiredError() {
        var principal = TestConstants.principal(42L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());

        doThrow(new InviteLinkExpiredException(7L))
                .when(inviteLinkService)
                .redeemInviteLink(eq("tok"), any(PlaygroundPrincipal.class));

        graphQlTester
                .document("""
                        mutation {
                          redeemInviteLink(input: { token: "tok" }) {
                            __typename
                            ... on InviteLinkExpiredError {
                              linkId
                            }
                          }
                        }
                        """)
                .execute()
                .path("redeemInviteLink.__typename")
                .entity(String.class)
                .isEqualTo("InviteLinkExpiredError");
    }

    @Test
    void redeemInviteLink_leagueArchived_mapsToInvitationOwnerArchivedError_withoutId() {
        assertRedeemArchivedAnswer(
                new LeagueArchivedException(777L),
                "LEAGUE",
                "This league is archived and isn't accepting new members.");
    }

    @Test
    void redeemInviteLink_groupArchived_mapsToInvitationOwnerArchivedError_withoutId() {
        assertRedeemArchivedAnswer(
                new GroupArchivedException(777L), "GROUP", "This group is archived and isn't accepting new members.");
    }

    /** The answer is the fixed copy and the owner type only: the exception's owner id (777) never reaches it. */
    private void assertRedeemArchivedAnswer(RuntimeException exception, String ownerType, String message) {
        var principal = TestConstants.principal(42L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());
        doThrow(exception).when(inviteLinkService).redeemInviteLink(eq("tok"), any(PlaygroundPrincipal.class));

        Map<String, Object> answer = graphQlTester
                .document("""
                        mutation {
                          redeemInviteLink(input: { token: "tok" }) {
                            __typename
                            ... on Error { message }
                            ... on InvitationOwnerArchivedError { ownerType }
                          }
                        }
                        """)
                .execute()
                .path("redeemInviteLink")
                .entity(new ParameterizedTypeReference<Map<String, Object>>() {})
                .get();

        assertThat(answer)
                .containsOnlyKeys("__typename", "message", "ownerType")
                .containsEntry("__typename", "InvitationOwnerArchivedError")
                .containsEntry("message", message)
                .containsEntry("ownerType", ownerType);
        assertThat(answer.toString()).doesNotContain("777");
    }
}
