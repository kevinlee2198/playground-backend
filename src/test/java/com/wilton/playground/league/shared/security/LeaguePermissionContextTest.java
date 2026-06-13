package com.wilton.playground.league.shared.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.security.LeaguePrincipalAttributes;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
    }

    @Test
    void gameResultResource_buildsGameResultKindIdAndLeagueDerivedAttributes() {
        League league = league(200L, 300L, LeagueVisibility.PUBLIC);

        PermissionResource resource = permissionContext.gameResultResource(100L, league, List.of(400L, 401L));

        assertThat(resource.getKind()).isEqualTo("game_result");
        assertThat(resource.getId()).isEqualTo("100");
        // Children of a League carry the parent's visibility as leagueVisibility (not visibility) so a
        // single attribute name is read by every league-derived Cerbos policy.
        assertThat(resource.getAttributes()).containsKeys("leagueId", "organizationId", "leagueVisibility", "teamIds");
    }

    @Test
    void gameResultResource_skipsNullSourceTeamIdsWithoutThrowing() {
        League league = league(200L, 300L, LeagueVisibility.UNLISTED);

        // A team instance with a null sourceTeamId (e.g. an ad-hoc instance) must not NPE the
        // teamIds attribute construction.
        assertThatCode(() -> permissionContext.gameResultResource(100L, league, Arrays.asList(400L, null, 401L)))
                .doesNotThrowAnyException();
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
