package com.wilton.playground.league.shared.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.core.domain.GameMember;
import com.wilton.playground.core.repository.GameMemberRepository;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.service.GameAthleteUserIdResolver;
import com.wilton.playground.league.competition.repository.LeagueTeamPlayerRepository;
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
    private static final Long COMMUNITY_ID = 10L;

    @Mock
    private GameAthleteUserIdResolver athletes;

    @Mock
    private GameSideRepository gameSideRepository;

    @Mock
    private LeagueTeamPlayerRepository teamPlayerRepository;

    @Mock
    private MembershipRepository membershipRepository;

    @Mock
    private GameMemberRepository gameMemberRepository;

    private NotificationRecipients recipients;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        recipients = new NotificationRecipients(
                athletes, gameSideRepository, teamPlayerRepository, membershipRepository, gameMemberRepository);
    }

    @Nested
    class GameCaptains {

        @Test
        void resolvesCaptainsThroughTheLeagueTeams() {
            when(gameSideRepository.findLeagueTeamIdsByGameId(GAME_ID)).thenReturn(List.of(100L, 101L));
            when(teamPlayerRepository.findUserIdsOfCaptains(List.of(100L, 101L)))
                    .thenReturn(Set.of(7L, 8L));

            assertThat(recipients.gameCaptains(GAME_ID)).containsExactlyInAnyOrder(7L, 8L);
        }

        @Test
        void gameWithoutLeagueTeams_doesNotQueryTeams() {
            when(gameSideRepository.findLeagueTeamIdsByGameId(GAME_ID)).thenReturn(List.of());

            assertThat(recipients.gameCaptains(GAME_ID)).isEmpty();
            verify(teamPlayerRepository, never()).findUserIdsOfCaptains(any());
        }
    }

    @Nested
    class Memberships {

        @Test
        void communityMembers() {
            when(membershipRepository.findUserIds(COMMUNITY_ID)).thenReturn(Set.of(1L, 2L));

            assertThat(recipients.communityMembers(COMMUNITY_ID)).containsExactlyInAnyOrder(1L, 2L);
        }

        @Test
        void communityAdmins() {
            when(membershipRepository.findUserIdsByRole(COMMUNITY_ID, MembershipRole.ADMIN))
                    .thenReturn(Set.of(1L));

            assertThat(recipients.communityAdmins(COMMUNITY_ID)).containsExactly(1L);
        }

        @Test
        void gameManagers_areOwnerAndEditors() {
            when(gameMemberRepository.findByGame_Id(GAME_ID)).thenReturn(List.of(gameMember(5L), gameMember(6L)));

            assertThat(recipients.gameManagers(GAME_ID)).containsExactlyInAnyOrder(5L, 6L);
        }
    }

    private static GameMember gameMember(Long userId) {
        PlaygroundUser user = new PlaygroundUser();
        user.setId(userId);
        GameMember member = new GameMember();
        member.setUser(user);
        return member;
    }
}
