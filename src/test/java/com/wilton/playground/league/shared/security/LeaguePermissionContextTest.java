package com.wilton.playground.league.shared.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.security.LeaguePrincipalAttributes;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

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
    void gameResultResource_skipsNullSourceTeamIdsWithoutThrowing() {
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

    private static String stringAttribute(PermissionResource resource, String name) {
        return resource.getAttributes().get(name).getAttributeValue().toValue().getStringValue();
    }

    private static PlaygroundPrincipal principal() {
        return new PlaygroundPrincipal(
                7L,
                "user7",
                "u7@example.com",
                "First",
                "Last",
                "User 7",
                Set.of(new SimpleGrantedAuthority("ROLE_USER")),
                Locale.US,
                new ConcurrentHashMap<>());
    }

    private static League league(Long id, Long orgId, LeagueVisibility visibility) {
        League l = new League();
        l.setId(id);
        l.setOrganizationId(orgId);
        l.setSlug("league-" + id);
        l.setName("League " + id);
        l.setSportType(SportType.BASKETBALL);
        l.setVisibility(visibility);
        l.setTimezone("UTC");
        l.setCreatedByUserId(1L);
        return l;
    }
}
