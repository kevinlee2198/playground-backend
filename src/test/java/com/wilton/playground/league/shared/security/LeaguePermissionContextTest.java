package com.wilton.playground.league.shared.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.google.protobuf.Value;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.security.CommunityRoles;
import com.wilton.playground.league.security.LeaguePrincipalAttributes;
import com.wilton.playground.league.shared.domain.MembershipRole;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class LeaguePermissionContextTest {

    @Mock
    private PermissionService permissionService;

    @Mock
    private LeaguePrincipalAttributes leagueAttrs;

    private LeaguePermissionContext permissionContext;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        permissionContext = new LeaguePermissionContext(permissionService, leagueAttrs);
        when(leagueAttrs.communityRoles(any())).thenReturn(CommunityRoles.NONE);
    }

    @Test
    void gameResultResource_buildsGameResultKindIdAndLeagueDerivedAttributes() {
        League league = league(200L, 300L, LeagueVisibility.PUBLIC);

        PermissionResource resource = permissionContext.gameResultResource(100L, league, List.of(400L, 401L));

        assertThat(resource.getKind()).isEqualTo("game_result");
        assertThat(resource.getId()).isEqualTo("100");
        assertThat(resource.getAttributes()).containsOnlyKeys("communityId", "leagueVisibility", "teamIds");
    }

    @Test
    void aMembership_isAskedAboutWithItsCommunity_andWhoseItIs() {
        PermissionResource resource = LeaguePermissionContext.membershipResource(200L, 321L, 7L);

        assertThat(resource.getKind()).isEqualTo(ResourceKinds.MEMBERSHIP);
        assertThat(resource.getId()).isEqualTo("321");
        assertThat(resource.getAttributes()).containsOnlyKeys("communityId", "userId");
        assertThat(stringAttribute(resource, "communityId")).isEqualTo("200");
        assertThat(stringAttribute(resource, "userId")).isEqualTo("7");
        assertThat(LeaguePermissionContext.membershipResource(200L, null, null).getAttributes())
                .containsOnlyKeys("communityId");
    }

    @Test
    void gameResultResource_skipsNullLeagueTeamIdsWithoutThrowing() {
        League league = league(200L, 300L, LeagueVisibility.UNLISTED);

        assertThatCode(() -> permissionContext.gameResultResource(100L, league, Arrays.asList(400L, null, 401L)))
                .doesNotThrowAnyException();
    }

    @Test
    void assertLeagueAdmin_allowed_checksActionOnLeagueResource() {
        League league = league(200L, 300L, LeagueVisibility.UNLISTED);
        when(permissionService.hasPermission(any(), any(PermissionActionsOnResource.class)))
                .thenReturn(Map.of(PlaygroundResourceAction.UPDATE, true));

        permissionContext.assertLeagueAdmin(principal(), league, PlaygroundResourceAction.UPDATE);

        ArgumentCaptor<PermissionActionsOnResource> captor = ArgumentCaptor.forClass(PermissionActionsOnResource.class);
        verify(permissionService).hasPermission(any(), captor.capture());
        assertThat(captor.getValue().getResourceActions()).containsExactly(PlaygroundResourceAction.UPDATE);
        PermissionResource resource = captor.getValue().getResource();
        assertThat(resource.getKind()).isEqualTo(ResourceKinds.LEAGUE);
        assertThat(resource.getId()).isEqualTo("200");
        assertThat(resource.getAttributes()).hasSize(2);
        assertThat(stringAttribute(resource, "communityId")).isEqualTo("200");
        assertThat(stringAttribute(resource, "leagueVisibility")).isEqualTo("UNLISTED");
    }

    @Test
    void assertLeagueAdmin_denied_throwsInsufficientLeagueRoleForThatLeague() {
        League league = league(200L, 300L, LeagueVisibility.PUBLIC);
        when(permissionService.hasPermission(any(), any(PermissionActionsOnResource.class)))
                .thenReturn(Map.of(PlaygroundResourceAction.UPDATE, false));

        assertThatThrownBy(
                        () -> permissionContext.assertLeagueAdmin(principal(), league, PlaygroundResourceAction.UPDATE))
                .isInstanceOfSatisfying(
                        InsufficientLeagueRoleException.class,
                        e -> assertThat(e.getLeagueId()).isEqualTo(200L))
                .hasMessage("Insufficient role on League 200: requires LEAGUE_ADMIN");
    }

    @Test
    void aVisitor_isAskedAboutWithTheRoleOfAVisitor_andNoRolesAreLookedUp() {
        PermissionPrincipal asked = principalAskedAbout(null);

        assertThat(asked.getRoles()).containsExactly("anonymous");
        verifyNoInteractions(leagueAttrs);
    }

    @Test
    void aSignedInPerson_isAskedAboutAsAUser_withTheRolesTheyHoldInEveryKind() {
        when(leagueAttrs.communityRoles(any()))
                .thenReturn(new CommunityRoles(
                        Map.of(1L, MembershipRole.SCOREKEEPER), Map.of(2L, MembershipRole.MEMBER), Set.of(3L)));

        PermissionPrincipal asked = principalAskedAbout(principal());

        assertThat(asked.getRoles()).containsExactly("user");
        assertThat(asked.getAttributes()).containsOnlyKeys("communityRoles", "captainOfLeagueTeamIds");
        assertThat(asked.getAttributes()
                        .get("communityRoles")
                        .getAttributeValue()
                        .toValue()
                        .getStructValue()
                        .getFieldsMap())
                .containsOnly(
                        entry("1", stringValue("SCOREKEEPER")),
                        entry("2", stringValue("MEMBER")),
                        entry("3", stringValue("ADMIN")));
    }

    private static Value stringValue(String value) {
        return Value.newBuilder().setStringValue(value).build();
    }

    private PermissionPrincipal principalAskedAbout(PlaygroundPrincipal caller) {
        permissionContext.isAllowed(
                caller,
                permissionContext.leagueResource(league(200L, 300L, LeagueVisibility.PUBLIC)),
                PlaygroundResourceAction.READ);
        ArgumentCaptor<PermissionPrincipal> captor = ArgumentCaptor.forClass(PermissionPrincipal.class);
        verify(permissionService).hasPermission(captor.capture(), any(PermissionActionsOnResource.class));
        return captor.getValue();
    }

    private static String stringAttribute(PermissionResource resource, String name) {
        return resource.getAttributes().get(name).getAttributeValue().toValue().getStringValue();
    }

    private static PlaygroundPrincipal principal() {
        return TestConstants.principal(7L);
    }

    private static League league(Long id, Long orgId, LeagueVisibility visibility) {
        League l = new League();
        l.setId(id);
        l.setOrganizationId(orgId);
        l.setName("League " + id);
        l.setSportType(SportType.BASKETBALL);
        l.setVisibility(visibility);
        l.setTimezone("UTC");
        l.setCreatedByUserId(1L);
        return l;
    }
}
