package com.wilton.playground.core.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.google.protobuf.Value;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.service.GameCommunityAccessLookup;
import com.wilton.playground.core.service.GameCommunityAccessLookup.CommunityAccess;
import com.wilton.playground.core.service.GameLeagueTeams;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class GamePermissionPrincipalsTest {

    @Mock
    private GameCommunityAccessLookup communityAccessLookup;

    @Mock
    private GameLeagueTeams gameLeagueTeams;

    private GamePermissionPrincipals principals;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        principals = new GamePermissionPrincipals(communityAccessLookup, gameLeagueTeams);
    }

    @Test
    void buildWithLeagueTeams_addsTheTeamsToWhatBuildGives_andOnlyThere() {
        PlaygroundPrincipal principal = TestConstants.principal(7L);
        when(communityAccessLookup.load(principal))
                .thenReturn(new CommunityAccess(Set.of(10L), Set.of(), Set.of(), Set.of(), Set.of()));
        when(gameLeagueTeams.captainOfLeagueTeamIds(principal)).thenReturn(Set.of(60L));
        when(gameLeagueTeams.playsForLeagueTeamIds(principal)).thenReturn(Set.of(60L, 61L));

        assertThat(principals.build(principal).getAttributes())
                .doesNotContainKeys(
                        GamePermissionPrincipals.CAPTAIN_OF_LEAGUE_TEAM_IDS,
                        GamePermissionPrincipals.PLAYS_FOR_LEAGUE_TEAM_IDS);
        verifyNoInteractions(gameLeagueTeams);
        PermissionPrincipal result = principals.buildWithLeagueTeams(principal);

        assertThat(stringList(result.getAttributes().get(GamePermissionPrincipals.GROUP_MEMBER_IDS)))
                .containsExactly("10");
        assertThat(stringList(result.getAttributes().get(GamePermissionPrincipals.CAPTAIN_OF_LEAGUE_TEAM_IDS)))
                .containsExactly("60");
        assertThat(stringList(result.getAttributes().get(GamePermissionPrincipals.PLAYS_FOR_LEAGUE_TEAM_IDS)))
                .containsExactlyInAnyOrder("60", "61");
    }

    @Test
    void buildWithLeagueTeams_anonymous_skipsTheLookup() {
        assertThat(principals.buildWithLeagueTeams(null).getAttributes())
                .isEqualTo(principals.build(null).getAttributes());
        verifyNoInteractions(gameLeagueTeams);
    }

    @Test
    void build_addsWhatThePersonRunsAndBelongsToAsStringLists() {
        PlaygroundPrincipal principal = TestConstants.principal(7L);
        when(communityAccessLookup.load(principal))
                .thenReturn(new CommunityAccess(
                        Set.of(10L, 11L), Set.of(11L), Set.of(12L, 13L, 14L, 15L), Set.of(12L, 13L), Set.of(14L)));

        PermissionPrincipal result = principals.build(principal);

        assertThat(result.getId()).isEqualTo("7");
        assertThat(result.getRoles())
                .isEqualTo(SecurityUtil.convertPlaygroundUserToPermissionPrincipal(principal)
                        .getRoles());
        assertThat(stringList(result.getAttributes().get(GamePermissionPrincipals.GROUP_MEMBER_IDS)))
                .containsExactlyInAnyOrder("10", "11");
        assertThat(stringList(result.getAttributes().get(GamePermissionPrincipals.GROUP_ADMIN_IDS)))
                .containsExactly("11");
        assertThat(stringList(result.getAttributes().get(GamePermissionPrincipals.LEAGUE_MEMBER_IDS)))
                .containsExactlyInAnyOrder("12", "13", "14", "15");
        assertThat(stringList(result.getAttributes().get(GamePermissionPrincipals.LEAGUE_ADMIN_IDS)))
                .containsExactlyInAnyOrder("12", "13");
        assertThat(stringList(result.getAttributes().get(GamePermissionPrincipals.LEAGUE_SCOREKEEPER_IDS)))
                .containsExactly("14");
    }

    @Test
    void build_anonymous_skipsTheLookup() {
        PermissionPrincipal result = principals.build(null);

        verify(communityAccessLookup, never()).load(any());
        assertThat(result.getAttributes())
                .doesNotContainKeys(
                        GamePermissionPrincipals.GROUP_MEMBER_IDS,
                        GamePermissionPrincipals.GROUP_ADMIN_IDS,
                        GamePermissionPrincipals.LEAGUE_ADMIN_IDS,
                        GamePermissionPrincipals.LEAGUE_SCOREKEEPER_IDS);
    }

    private static List<String> stringList(PermissionAttribute attribute) {
        return attribute.getAttributeValue().toValue().getListValue().getValuesList().stream()
                .map(Value::getStringValue)
                .toList();
    }
}
