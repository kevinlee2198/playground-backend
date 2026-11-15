package com.wilton.playground.league.competition.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueMembership;
import com.wilton.playground.league.competition.domain.LeagueRole;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.event.LeagueMembershipChangedEvent;
import com.wilton.playground.league.competition.event.LeagueTeamCaptainChangedEvent;
import com.wilton.playground.league.competition.repository.LeagueMembershipRepository;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.security.LeaguePrincipalAttributes;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class LeagueMembershipServiceImplTest {

    private static final Long ADMIN_ID = 7L;
    private static final Long ORG_ID = 42L;
    private static final Long LEAGUE_ID = 100L;
    private static final Long TARGET_USER_ID = 500L;
    private static final Long SEASON_ID = 200L;

    @Mock
    private LeagueMembershipRepository membershipRepository;

    @Mock
    private LeagueRepository leagueRepository;

    @Mock
    private SeasonRepository seasonRepository;

    @Mock
    private LeagueTeamRepository leagueTeamRepository;

    @Mock
    private LeaguePermissionContext permissionContext;

    @Mock
    private OwnerArchiveGate ownerArchiveGate;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    private LeagueMembershipServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new LeagueMembershipServiceImpl(
                membershipRepository,
                leagueRepository,
                seasonRepository,
                leagueTeamRepository,
                permissionContext,
                ownerArchiveGate,
                eventPublisher);
    }

    @Nested
    class AddMember {

        @Test
        void nonAdmin_deniedBeforeAnyWrite() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league()));
            doThrow(new AccessDeniedException("nope"))
                    .when(permissionContext)
                    .assertAllowed(any(), any(), eq(PlaygroundResourceAction.ADD));

            // addLeagueMember must gate on the Cerbos `add` rule (league admin). Denial happens before
            // any membership row is written — closing the gap where any authenticated user could add
            // members to any league.
            assertThatThrownBy(() -> service.addMember(LEAGUE_ID, TARGET_USER_ID, LeagueRole.MEMBER, principal()))
                    .isInstanceOf(AccessDeniedException.class);

            verify(membershipRepository, never()).save(any());
            verifyNoInteractions(eventPublisher);
        }

        @Test
        void admin_createsActiveMembershipAfterAuthorization() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league()));
            when(membershipRepository.findByLeagueIdAndUserIdAndDepartedAtIsNull(LEAGUE_ID, TARGET_USER_ID))
                    .thenReturn(Optional.empty());
            when(membershipRepository.save(any(LeagueMembership.class))).thenAnswer(inv -> {
                LeagueMembership m = inv.getArgument(0);
                if (m.getId() == null) {
                    m.setId(999L);
                }
                return m;
            });

            LeagueMembership result = service.addMember(LEAGUE_ID, TARGET_USER_ID, LeagueRole.MEMBER, principal());

            assertThat(result.getUserId()).isEqualTo(TARGET_USER_ID);
            assertThat(result.getRole()).isEqualTo(LeagueRole.MEMBER);
            verify(permissionContext).assertAllowed(any(), any(), eq(PlaygroundResourceAction.ADD));
            verify(membershipRepository).save(any(LeagueMembership.class));

            ArgumentCaptor<LeagueMembershipChangedEvent> eventCaptor =
                    ArgumentCaptor.forClass(LeagueMembershipChangedEvent.class);
            verify(eventPublisher).publishEvent(eventCaptor.capture());
            assertThat(eventCaptor.getValue().added())
                    .containsExactly(
                            new LeagueMembershipChangedEvent.MembershipAdded(TARGET_USER_ID, LeagueRole.MEMBER));
            assertThat(eventCaptor.getValue().actorUserId()).isEqualTo(ADMIN_ID);
        }

        @Test
        void archived_admin_throwsLeagueArchived_afterAdd() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league()));
            doThrow(new LeagueArchivedException(LEAGUE_ID))
                    .when(ownerArchiveGate)
                    .requireNotArchived(OwnerType.LEAGUE, LEAGUE_ID);

            assertThatThrownBy(() -> service.addMember(LEAGUE_ID, TARGET_USER_ID, LeagueRole.MEMBER, principal()))
                    .isInstanceOf(LeagueArchivedException.class)
                    .hasMessage("League 100 is archived");

            InOrder order = inOrder(permissionContext, ownerArchiveGate);
            order.verify(permissionContext).assertAllowed(any(), any(), eq(PlaygroundResourceAction.ADD));
            order.verify(ownerArchiveGate).requireNotArchived(OwnerType.LEAGUE, LEAGUE_ID);
            verify(membershipRepository, never()).save(any());
            verifyNoInteractions(eventPublisher);
        }

        @Test
        void archived_nonAdmin_throwsAccessDenied_gateNeverCalled() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league()));
            doThrow(new AccessDeniedException("nope"))
                    .when(permissionContext)
                    .assertAllowed(any(), any(), eq(PlaygroundResourceAction.ADD));
            doThrow(new LeagueArchivedException(LEAGUE_ID))
                    .when(ownerArchiveGate)
                    .requireNotArchived(OwnerType.LEAGUE, LEAGUE_ID);

            assertThatThrownBy(() -> service.addMember(LEAGUE_ID, TARGET_USER_ID, LeagueRole.MEMBER, principal()))
                    .isInstanceOf(AccessDeniedException.class);

            verifyNoInteractions(ownerArchiveGate);
        }

        @Test
        void archived_existingMember_throwsLeagueArchived() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league()));
            LeagueMembership existing = new LeagueMembership();
            existing.setLeagueId(LEAGUE_ID);
            existing.setUserId(TARGET_USER_ID);
            when(membershipRepository.findByLeagueIdAndUserIdAndDepartedAtIsNull(LEAGUE_ID, TARGET_USER_ID))
                    .thenReturn(Optional.of(existing));
            doThrow(new LeagueArchivedException(LEAGUE_ID))
                    .when(ownerArchiveGate)
                    .requireNotArchived(OwnerType.LEAGUE, LEAGUE_ID);

            assertThatThrownBy(() -> service.addMember(LEAGUE_ID, TARGET_USER_ID, LeagueRole.MEMBER, principal()))
                    .isInstanceOf(LeagueArchivedException.class);
        }
    }

    @Nested
    class CreateOrReactivate {

        @Test
        void createOrReactivate_gateBeforeLookupBeforeSave() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league()));
            when(membershipRepository.findByLeagueIdAndUserIdAndDepartedAtIsNull(LEAGUE_ID, TARGET_USER_ID))
                    .thenReturn(Optional.empty());
            when(membershipRepository.save(any(LeagueMembership.class))).thenAnswer(inv -> inv.getArgument(0));

            service.createOrReactivate(LEAGUE_ID, TARGET_USER_ID, LeagueRole.MEMBER, ADMIN_ID);

            InOrder order = inOrder(ownerArchiveGate, membershipRepository);
            order.verify(ownerArchiveGate).requireNotArchived(OwnerType.LEAGUE, LEAGUE_ID);
            order.verify(membershipRepository).findByLeagueIdAndUserIdAndDepartedAtIsNull(LEAGUE_ID, TARGET_USER_ID);
            order.verify(membershipRepository).save(any(LeagueMembership.class));
        }
    }

    @Nested
    class RemoveMember {

        @Test
        void admin_departsMemberAndPublishesRemovalWithActor() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league()));
            LeagueMembership active = new LeagueMembership();
            active.setId(1L);
            active.setLeagueId(LEAGUE_ID);
            active.setUserId(TARGET_USER_ID);
            active.setRole(LeagueRole.MEMBER);
            when(membershipRepository.findByLeagueIdAndUserIdAndDepartedAtIsNull(LEAGUE_ID, TARGET_USER_ID))
                    .thenReturn(Optional.of(active));
            when(membershipRepository.save(any(LeagueMembership.class))).thenAnswer(inv -> inv.getArgument(0));

            LeagueMembership result = service.removeMember(LEAGUE_ID, TARGET_USER_ID, principal());

            assertThat(result.getDepartedAt()).isNotNull();
            ArgumentCaptor<LeagueMembershipChangedEvent> eventCaptor =
                    ArgumentCaptor.forClass(LeagueMembershipChangedEvent.class);
            verify(eventPublisher).publishEvent(eventCaptor.capture());
            assertThat(eventCaptor.getValue().removedUserIds()).containsExactly(TARGET_USER_ID);
            assertThat(eventCaptor.getValue().actorUserId()).isEqualTo(ADMIN_ID);
        }

        @Test
        void captain_isClearedOnTheirTeamsWithAnEventPerTeam() {
            stubActiveMember();
            Season season = new Season();
            season.setId(SEASON_ID);
            when(seasonRepository.findByLeagueId(LEAGUE_ID)).thenReturn(List.of(season));
            LeagueTeam reds = captainedTeam(11L);
            LeagueTeam blues = captainedTeam(12L);
            when(leagueTeamRepository.findByCaptainUserIdAndSeasonIdIn(TARGET_USER_ID, List.of(SEASON_ID)))
                    .thenReturn(List.of(reds, blues));

            service.removeMember(LEAGUE_ID, TARGET_USER_ID, principal());

            assertThat(reds.getCaptainUserId()).isNull();
            assertThat(blues.getCaptainUserId()).isNull();
            verify(leagueTeamRepository).saveAll(List.of(reds, blues));
            ArgumentCaptor<LeagueTeamCaptainChangedEvent> captor =
                    ArgumentCaptor.forClass(LeagueTeamCaptainChangedEvent.class);
            verify(eventPublisher, times(2)).publishEvent(captor.capture());
            assertThat(captor.getAllValues())
                    .containsExactly(
                            new LeagueTeamCaptainChangedEvent(11L, LEAGUE_ID, TARGET_USER_ID, null, ADMIN_ID),
                            new LeagueTeamCaptainChangedEvent(12L, LEAGUE_ID, TARGET_USER_ID, null, ADMIN_ID));
        }

        @Test
        void leavingCaptain_isClearedAndEventIsAttributedToTheLeaver() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league()));
            LeagueMembership active = new LeagueMembership();
            active.setId(2L);
            active.setLeagueId(LEAGUE_ID);
            active.setUserId(ADMIN_ID);
            active.setRole(LeagueRole.MEMBER);
            when(membershipRepository.findByLeagueIdAndUserIdAndDepartedAtIsNull(LEAGUE_ID, ADMIN_ID))
                    .thenReturn(Optional.of(active));
            when(membershipRepository.save(any(LeagueMembership.class))).thenAnswer(inv -> inv.getArgument(0));
            Season season = new Season();
            season.setId(SEASON_ID);
            when(seasonRepository.findByLeagueId(LEAGUE_ID)).thenReturn(List.of(season));
            LeagueTeam reds = captainedTeam(11L);
            reds.setCaptainUserId(ADMIN_ID);
            LeagueTeam blues = captainedTeam(12L);
            blues.setCaptainUserId(ADMIN_ID);
            when(leagueTeamRepository.findByCaptainUserIdAndSeasonIdIn(ADMIN_ID, List.of(SEASON_ID)))
                    .thenReturn(List.of(reds, blues));

            service.leaveLeague(LEAGUE_ID, principal());

            assertThat(reds.getCaptainUserId()).isNull();
            assertThat(blues.getCaptainUserId()).isNull();
            verify(leagueTeamRepository).saveAll(List.of(reds, blues));
            ArgumentCaptor<LeagueTeamCaptainChangedEvent> captor =
                    ArgumentCaptor.forClass(LeagueTeamCaptainChangedEvent.class);
            verify(eventPublisher, times(2)).publishEvent(captor.capture());
            assertThat(captor.getAllValues())
                    .containsExactly(
                            new LeagueTeamCaptainChangedEvent(11L, LEAGUE_ID, ADMIN_ID, null, ADMIN_ID),
                            new LeagueTeamCaptainChangedEvent(12L, LEAGUE_ID, ADMIN_ID, null, ADMIN_ID));
        }

        @Test
        void nonCaptain_leavesTeamsUntouchedAndPublishesNoCaptainEvent() {
            stubActiveMember();
            Season season = new Season();
            season.setId(SEASON_ID);
            when(seasonRepository.findByLeagueId(LEAGUE_ID)).thenReturn(List.of(season));
            when(leagueTeamRepository.findByCaptainUserIdAndSeasonIdIn(TARGET_USER_ID, List.of(SEASON_ID)))
                    .thenReturn(List.of());

            service.removeMember(LEAGUE_ID, TARGET_USER_ID, principal());

            verify(leagueTeamRepository, never()).saveAll(any());
            verify(eventPublisher, never()).publishEvent(any(LeagueTeamCaptainChangedEvent.class));
        }

        private void stubActiveMember() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league()));
            LeagueMembership active = new LeagueMembership();
            active.setId(1L);
            active.setLeagueId(LEAGUE_ID);
            active.setUserId(TARGET_USER_ID);
            active.setRole(LeagueRole.MEMBER);
            when(membershipRepository.findByLeagueIdAndUserIdAndDepartedAtIsNull(LEAGUE_ID, TARGET_USER_ID))
                    .thenReturn(Optional.of(active));
            when(membershipRepository.save(any(LeagueMembership.class))).thenAnswer(inv -> inv.getArgument(0));
        }

        private LeagueTeam captainedTeam(Long id) {
            LeagueTeam team = new LeagueTeam();
            team.setId(id);
            team.setSeasonId(SEASON_ID);
            team.setCaptainUserId(TARGET_USER_ID);
            return team;
        }
    }

    /**
     * Role data is memoised on the request principal (B2.1); a write that changes the caller's own
     * role must drop that memo so the same request's field resolvers re-load the post-write roles.
     */
    @Nested
    class PrincipalMemo {

        @Test
        void leaveLeague_clearsPrincipalAttributes() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league()));
            stubActive(ADMIN_ID);
            PlaygroundPrincipal principal = principal();
            principal
                    .attributes()
                    .put(LeaguePrincipalAttributes.ATTR_LEAGUE_ROLES, Map.of(LEAGUE_ID, LeagueRole.MEMBER));

            service.leaveLeague(LEAGUE_ID, principal);

            assertThat(principal.attributes()).isEmpty();
        }

        @Test
        void removeMember_otherUser_keepsPrincipalAttributes() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league()));
            stubActive(TARGET_USER_ID);
            PlaygroundPrincipal principal = principal();
            principal
                    .attributes()
                    .put(LeaguePrincipalAttributes.ATTR_LEAGUE_ROLES, Map.of(LEAGUE_ID, LeagueRole.ADMIN));

            service.removeMember(LEAGUE_ID, TARGET_USER_ID, principal);

            assertThat(principal.attributes())
                    .containsOnlyKeys(LeaguePrincipalAttributes.ATTR_LEAGUE_ROLES)
                    .containsEntry(LeaguePrincipalAttributes.ATTR_LEAGUE_ROLES, Map.of(LEAGUE_ID, LeagueRole.ADMIN));
        }

        @Test
        void removeMember_self_clearsPrincipalAttributes() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league()));
            stubActive(ADMIN_ID);
            PlaygroundPrincipal principal = seededPrincipal();

            service.removeMember(LEAGUE_ID, ADMIN_ID, principal);

            assertThat(principal.attributes()).isEmpty();
        }

        @Test
        void promoteToAdmin_self_clearsPrincipalAttributes() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league()));
            stubActive(ADMIN_ID);
            PlaygroundPrincipal principal = seededPrincipal();

            service.promoteToAdmin(LEAGUE_ID, ADMIN_ID, principal);

            assertThat(principal.attributes()).isEmpty();
        }

        @Test
        void demoteFromAdmin_self_clearsPrincipalAttributes() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league()));
            stubActive(ADMIN_ID, LeagueRole.ADMIN);
            when(membershipRepository.countByLeagueIdAndRoleAndDepartedAtIsNull(LEAGUE_ID, LeagueRole.ADMIN))
                    .thenReturn(2L);
            PlaygroundPrincipal principal = seededPrincipal();

            service.demoteFromAdmin(LEAGUE_ID, ADMIN_ID, principal);

            assertThat(principal.attributes()).isEmpty();
        }

        @Test
        void promoteToAdmin_otherUser_keepsPrincipalAttributes() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league()));
            stubActive(TARGET_USER_ID);
            PlaygroundPrincipal principal = seededPrincipal();

            service.promoteToAdmin(LEAGUE_ID, TARGET_USER_ID, principal);

            assertThat(principal.attributes()).containsOnlyKeys(LeaguePrincipalAttributes.ATTR_LEAGUE_ROLES);
        }

        /** An org admin who is not a league member may add themselves (league_admin matches org admins). */
        @Test
        void addMember_self_clearsPrincipalAttributes() {
            stubNewMembership(ADMIN_ID);
            PlaygroundPrincipal principal = seededPrincipal();

            service.addMember(LEAGUE_ID, ADMIN_ID, LeagueRole.MEMBER, principal);

            assertThat(principal.attributes()).isEmpty();
        }

        @Test
        void addMember_otherUser_keepsPrincipalAttributes() {
            stubNewMembership(TARGET_USER_ID);
            PlaygroundPrincipal principal = seededPrincipal();

            service.addMember(LEAGUE_ID, TARGET_USER_ID, LeagueRole.MEMBER, principal);

            assertThat(principal.attributes()).containsOnlyKeys(LeaguePrincipalAttributes.ATTR_LEAGUE_ROLES);
        }

        private PlaygroundPrincipal seededPrincipal() {
            PlaygroundPrincipal principal = principal();
            principal.attributes().put(LeaguePrincipalAttributes.ATTR_LEAGUE_ROLES, Map.of());
            return principal;
        }

        private void stubNewMembership(Long userId) {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league()));
            when(membershipRepository.findByLeagueIdAndUserIdAndDepartedAtIsNull(LEAGUE_ID, userId))
                    .thenReturn(Optional.empty());
            when(membershipRepository.save(any(LeagueMembership.class))).thenAnswer(inv -> inv.getArgument(0));
        }

        private void stubActive(Long userId) {
            stubActive(userId, LeagueRole.MEMBER);
        }

        private void stubActive(Long userId, LeagueRole role) {
            LeagueMembership active = new LeagueMembership();
            active.setId(3L);
            active.setLeagueId(LEAGUE_ID);
            active.setUserId(userId);
            active.setRole(role);
            when(membershipRepository.findByLeagueIdAndUserIdAndDepartedAtIsNull(LEAGUE_ID, userId))
                    .thenReturn(Optional.of(active));
            when(membershipRepository.save(any(LeagueMembership.class))).thenAnswer(inv -> inv.getArgument(0));
        }
    }

    private League league() {
        League l = new League();
        l.setId(LEAGUE_ID);
        l.setOrganizationId(ORG_ID);
        l.setSlug("league-" + LEAGUE_ID);
        l.setName("League " + LEAGUE_ID);
        l.setSportType(SportType.BASKETBALL);
        l.setVisibility(LeagueVisibility.PUBLIC);
        l.setTimezone("UTC");
        l.setCreatedByUserId(1L);
        return l;
    }

    private static PlaygroundPrincipal principal() {
        return new PlaygroundPrincipal(
                ADMIN_ID,
                "user7",
                "u7@example.com",
                "First",
                "Last",
                "User 7",
                Set.of(new SimpleGrantedAuthority("ROLE_USER")),
                Locale.US,
                new ConcurrentHashMap<>());
    }
}
