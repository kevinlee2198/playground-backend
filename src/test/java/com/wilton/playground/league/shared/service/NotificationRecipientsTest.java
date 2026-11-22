package com.wilton.playground.league.shared.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.core.domain.GameMember;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.repository.GameMemberRepository;
import com.wilton.playground.core.repository.IndividualParticipantRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.league.casual.domain.GroupMembership;
import com.wilton.playground.league.casual.domain.GroupRole;
import com.wilton.playground.league.casual.repository.GroupMembershipRepository;
import com.wilton.playground.league.competition.domain.LeagueMembership;
import com.wilton.playground.league.competition.domain.LeagueRole;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.repository.LeagueMembershipRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.user.domain.PlaygroundUser;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class NotificationRecipientsTest {

    private static final Long GAME_ID = 200L;
    private static final Long LEAGUE_ID = 10L;
    private static final Long GROUP_ID = 11L;

    @Mock
    private TeamInstanceRepository teamInstanceRepository;

    @Mock
    private IndividualParticipantRepository individualParticipantRepository;

    @Mock
    private LeagueTeamRepository leagueTeamRepository;

    @Mock
    private LeagueMembershipRepository leagueMembershipRepository;

    @Mock
    private GroupMembershipRepository groupMembershipRepository;

    @Mock
    private GameMemberRepository gameMemberRepository;

    private NotificationRecipients recipients;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        recipients = new NotificationRecipients(
                teamInstanceRepository,
                individualParticipantRepository,
                leagueTeamRepository,
                leagueMembershipRepository,
                groupMembershipRepository,
                gameMemberRepository);
    }

    @Nested
    class GameRosters {

        @Test
        void unionsTeamRostersAndIndividualParticipants() {
            when(teamInstanceRepository.findUserIdsByGameId(GAME_ID)).thenReturn(Set.of(1L, 2L));
            when(individualParticipantRepository.findUserIdsByGameId(GAME_ID)).thenReturn(Set.of(2L, 3L));

            assertThat(recipients.gameRosters(GAME_ID)).containsExactlyInAnyOrder(1L, 2L, 3L);
        }
    }

    @Nested
    class GameCaptains {

        @Test
        void resolvesCaptainsThroughSourceTeams() {
            when(teamInstanceRepository.findByGame_IdIn(Set.of(GAME_ID)))
                    .thenReturn(List.of(teamInstance(100L), teamInstance(101L)));
            when(leagueTeamRepository.findByIdIn(Set.of(100L, 101L)))
                    .thenReturn(List.of(leagueTeam(100L, 7L), leagueTeam(101L, 8L)));

            assertThat(recipients.gameCaptains(GAME_ID)).containsExactlyInAnyOrder(7L, 8L);
        }

        @Test
        void skipsTeamWithoutCaptainAndInstanceWithoutSourceTeam() {
            when(teamInstanceRepository.findByGame_IdIn(Set.of(GAME_ID)))
                    .thenReturn(List.of(teamInstance(100L), teamInstance(null)));
            when(leagueTeamRepository.findByIdIn(Set.of(100L))).thenReturn(List.of(leagueTeam(100L, null)));

            assertThat(recipients.gameCaptains(GAME_ID)).isEmpty();
        }

        @Test
        void gameWithoutLeagueTeams_doesNotQueryTeams() {
            when(teamInstanceRepository.findByGame_IdIn(Set.of(GAME_ID))).thenReturn(List.of(teamInstance(null)));

            assertThat(recipients.gameCaptains(GAME_ID)).isEmpty();
            verify(leagueTeamRepository, never()).findByIdIn(any());
        }
    }

    @Nested
    class Memberships {

        @Test
        void leagueMembers() {
            when(leagueMembershipRepository.findByLeagueIdAndDepartedAtIsNull(LEAGUE_ID))
                    .thenReturn(List.of(leagueMembership(1L), leagueMembership(2L)));

            assertThat(recipients.leagueMembers(LEAGUE_ID)).containsExactlyInAnyOrder(1L, 2L);
        }

        @Test
        void leagueAdmins() {
            when(leagueMembershipRepository.findByLeagueIdAndRoleAndDepartedAtIsNull(LEAGUE_ID, LeagueRole.ADMIN))
                    .thenReturn(List.of(leagueMembership(1L)));

            assertThat(recipients.leagueAdmins(LEAGUE_ID)).containsExactly(1L);
        }

        @Test
        void groupMembers() {
            when(groupMembershipRepository.findByGroupIdAndDepartedAtIsNull(GROUP_ID))
                    .thenReturn(List.of(groupMembership(3L), groupMembership(4L)));

            assertThat(recipients.groupMembers(GROUP_ID)).containsExactlyInAnyOrder(3L, 4L);
        }

        @Test
        void groupAdmins() {
            when(groupMembershipRepository.findByGroupIdAndRoleAndDepartedAtIsNull(GROUP_ID, GroupRole.ADMIN))
                    .thenReturn(List.of(groupMembership(4L)));

            assertThat(recipients.groupAdmins(GROUP_ID)).containsExactly(4L);
        }

        @Test
        void gameManagers_areOwnerAndEditors() {
            when(gameMemberRepository.findByGame_Id(GAME_ID)).thenReturn(List.of(gameMember(5L), gameMember(6L)));

            assertThat(recipients.gameManagers(GAME_ID)).containsExactlyInAnyOrder(5L, 6L);
        }
    }

    private static TeamInstance teamInstance(Long sourceTeamId) {
        TeamInstance ti = new TeamInstance();
        ti.setSourceTeamId(sourceTeamId);
        return ti;
    }

    private static LeagueTeam leagueTeam(Long id, Long captainUserId) {
        LeagueTeam team = new LeagueTeam();
        team.setId(id);
        team.setCaptainUserId(captainUserId);
        return team;
    }

    private static LeagueMembership leagueMembership(Long userId) {
        LeagueMembership m = new LeagueMembership();
        m.setUserId(userId);
        return m;
    }

    private static GroupMembership groupMembership(Long userId) {
        GroupMembership m = new GroupMembership();
        m.setUserId(userId);
        return m;
    }

    private static GameMember gameMember(Long userId) {
        PlaygroundUser user = new PlaygroundUser();
        user.setId(userId);
        GameMember member = new GameMember();
        member.setUser(user);
        return member;
    }
}
