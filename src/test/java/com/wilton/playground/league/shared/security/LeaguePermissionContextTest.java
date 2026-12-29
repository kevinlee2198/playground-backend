package com.wilton.playground.league.shared.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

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
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.security.CommunityRoles;
import com.wilton.playground.league.security.LeaguePrincipalAttributes;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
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

    @Mock
    private LeagueRepository leagueRepository;

    private LeaguePermissionContext permissionContext;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        permissionContext = new LeaguePermissionContext(permissionService, leagueAttrs, leagueRepository);
        when(leagueAttrs.communityRoles(any())).thenReturn(CommunityRoles.NONE);
    }

    @Test
    void gameResultResource_buildsGameResultKindIdAndLeagueDerivedAttributes() {
        League league = league(200L, 300L, LeagueVisibility.PUBLIC);

        PermissionResource resource = permissionContext.gameResultResource(100L, league, List.of(400L, 401L));

        assertThat(resource.getKind()).isEqualTo("game_result");
        assertThat(resource.getId()).isEqualTo("100");
        assertThat(resource.getAttributes()).containsKeys("leagueId", "organizationId", "leagueVisibility", "teamIds");
    }

    @Test
    void aLeagueWithoutAnOrganization_isAskedAboutWithoutOne() {
        League league = league(200L, null, LeagueVisibility.PUBLIC);

        assertThat(permissionContext.leagueResource(league).getAttributes())
                .containsOnlyKeys("leagueId", "leagueVisibility");
        assertThat(permissionContext
                        .gameResultResource(100L, league, List.of(400L))
                        .getAttributes())
                .containsKeys("leagueId", "leagueVisibility", "teamIds")
                .doesNotContainKey("organizationId");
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
        assertThat(resource.getAttributes()).hasSize(3);
        assertThat(stringAttribute(resource, "leagueId")).isEqualTo("200");
        assertThat(stringAttribute(resource, "organizationId")).isEqualTo("300");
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
    void aSignedInPerson_isAskedAboutAsAUser_withTheRolesTheyHold() {
        PermissionPrincipal asked = principalAskedAbout(principal());

        assertThat(asked.getRoles()).containsExactly("user");
        assertThat(asked.getAttributes())
                .containsOnlyKeys("orgAdminIds", "leagueRoles", "groupRoles", "captainOfLeagueTeamIds");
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
