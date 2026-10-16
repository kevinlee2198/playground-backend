package com.wilton.playground.league.competition.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueMembership;
import com.wilton.playground.league.competition.domain.LeagueRole;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.competition.event.LeagueMembershipChangedEvent;
import com.wilton.playground.league.competition.repository.LeagueMembershipRepository;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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

    @Mock
    private LeagueMembershipRepository membershipRepository;

    @Mock
    private LeagueRepository leagueRepository;

    @Mock
    private LeaguePermissionContext permissionContext;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    private LeagueMembershipServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new LeagueMembershipServiceImpl(
                membershipRepository, leagueRepository, permissionContext, eventPublisher);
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
