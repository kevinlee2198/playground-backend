package com.wilton.playground.league.shared.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.core.domain.GameMember;
import com.wilton.playground.core.repository.GameMemberRepository;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.service.GameParticipantUserIdResolver;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.repository.MembershipRepository;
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
    private GameParticipantUserIdResolver participants;

    @Mock
    private GameSideRepository gameSideRepository;

    @Mock
    private LeagueTeamRepository leagueTeamRepository;

    @Mock
    private MembershipRepository membershipRepository;

    @Mock
    private GameMemberRepository gameMemberRepository;

    private NotificationRecipients recipients;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        recipients = new NotificationRecipients(
                participants, gameSideRepository, leagueTeamRepository, membershipRepository, gameMemberRepository);
    }

    @Nested
    class GameCaptains {

        @Test
        void resolvesCaptainsThroughTheLeagueTeams() {
            when(gameSideRepository.findLeagueTeamIdsByGameId(GAME_ID)).thenReturn(List.of(100L, 101L));
            when(leagueTeamRepository.findByIdIn(List.of(100L, 101L)))
                    .thenReturn(List.of(leagueTeam(100L, 7L), leagueTeam(101L, 8L)));

            assertThat(recipients.gameCaptains(GAME_ID)).containsExactlyInAnyOrder(7L, 8L);
        }

        @Test
        void skipsTeamWithoutCaptain() {
            when(gameSideRepository.findLeagueTeamIdsByGameId(GAME_ID)).thenReturn(List.of(100L));
            when(leagueTeamRepository.findByIdIn(List.of(100L))).thenReturn(List.of(leagueTeam(100L, null)));

            assertThat(recipients.gameCaptains(GAME_ID)).isEmpty();
        }

        @Test
        void gameWithoutLeagueTeams_doesNotQueryTeams() {
            when(gameSideRepository.findLeagueTeamIdsByGameId(GAME_ID)).thenReturn(List.of());

            assertThat(recipients.gameCaptains(GAME_ID)).isEmpty();
            verify(leagueTeamRepository, never()).findByIdIn(any());
        }
    }

    @Nested
    class Memberships {

        @Test
        void leagueMembers() {
            when(membershipRepository.findUserIds(LEAGUE_ID)).thenReturn(Set.of(1L, 2L));

            assertThat(recipients.leagueMembers(LEAGUE_ID)).containsExactlyInAnyOrder(1L, 2L);
        }

        @Test
        void leagueAdmins() {
            when(membershipRepository.findUserIdsByRole(LEAGUE_ID, MembershipRole.ADMIN))
                    .thenReturn(Set.of(1L));

            assertThat(recipients.leagueAdmins(LEAGUE_ID)).containsExactly(1L);
        }

        @Test
        void groupMembers() {
            when(membershipRepository.findUserIds(GROUP_ID)).thenReturn(Set.of(3L, 4L));

            assertThat(recipients.groupMembers(GROUP_ID)).containsExactlyInAnyOrder(3L, 4L);
        }

        @Test
        void groupAdmins() {
            when(membershipRepository.findUserIdsByRole(GROUP_ID, MembershipRole.ADMIN))
                    .thenReturn(Set.of(4L));

            assertThat(recipients.groupAdmins(GROUP_ID)).containsExactly(4L);
        }

        @Test
        void gameManagers_areOwnerAndEditors() {
            when(gameMemberRepository.findByGame_Id(GAME_ID)).thenReturn(List.of(gameMember(5L), gameMember(6L)));

            assertThat(recipients.gameManagers(GAME_ID)).containsExactlyInAnyOrder(5L, 6L);
        }
    }

    private static LeagueTeam leagueTeam(Long id, Long captainUserId) {
        LeagueTeam team = new LeagueTeam();
        team.setId(id);
        team.setCaptainUserId(captainUserId);
        return team;
    }

    private static GameMember gameMember(Long userId) {
        PlaygroundUser user = new PlaygroundUser();
        user.setId(userId);
        GameMember member = new GameMember();
        member.setUser(user);
        return member;
    }
}
