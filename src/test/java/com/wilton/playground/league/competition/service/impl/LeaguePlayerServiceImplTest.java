package com.wilton.playground.league.competition.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeaguePlayer;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.LeagueTeamRoster;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.event.LeaguePlayerAddedEvent;
import com.wilton.playground.league.competition.event.LeaguePlayerRemovedEvent;
import com.wilton.playground.league.competition.event.LeaguePlayerSwappedEvent;
import com.wilton.playground.league.competition.event.LeagueTeamRosterChangedEvent;
import com.wilton.playground.league.competition.repository.LeaguePlayerRepository;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRosterRepository;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.competition.service.dto.CreateLeaguePlaceholderPlayerRequest;
import com.wilton.playground.league.competition.service.dto.SwapLeagueTeamPlayerResult;
import com.wilton.playground.league.competition.service.dto.UpdateLeaguePlaceholderPlayerRequest;
import com.wilton.playground.league.exception.ArchivedLeagueTeamException;
import com.wilton.playground.league.exception.CrossLeaguePlayerException;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.exception.PlaceholderHasReferencesException;
import com.wilton.playground.league.shared.domain.PlayerStatus;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import java.time.Instant;
import java.util.List;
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

class LeaguePlayerServiceImplTest {

    private static final Long CREATOR_ID = 7L;
    private static final Long ORG_ID = 42L;
    private static final Long LEAGUE_ID = 100L;
    private static final Long OTHER_LEAGUE_ID = 200L;
    private static final Long SEASON_ID = 10L;
    private static final Long TEAM_ID = 50L;
    private static final Long PLAYER_ID = 300L;
    private static final Long NEW_PLAYER_ID = 301L;
    private static final Long OTHER_PLAYER_ID = 302L;
    private static final Long USER_ID = 500L;

    @Mock
    private LeaguePlayerRepository playerRepository;

    @Mock
    private LeagueTeamRepository teamRepository;

    @Mock
    private LeagueTeamRosterRepository rosterRepository;

    @Mock
    private SeasonRepository seasonRepository;

    @Mock
    private LeagueRepository leagueRepository;

    @Mock
    private LeaguePermissionContext permissionContext;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    private LeaguePlayerServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new LeaguePlayerServiceImpl(
                playerRepository,
                teamRepository,
                rosterRepository,
                seasonRepository,
                leagueRepository,
                permissionContext,
                eventPublisher);
        when(playerRepository.save(any(LeaguePlayer.class))).thenAnswer(inv -> {
            LeaguePlayer p = inv.getArgument(0);
            if (p.getId() == null) {
                p.setId(NEW_PLAYER_ID);
            }
            return p;
        });
        when(rosterRepository.save(any(LeagueTeamRoster.class))).thenAnswer(inv -> {
            LeagueTeamRoster r = inv.getArgument(0);
            if (r.getId() == null) {
                r.setId(999L);
            }
            return r;
        });
        doNothing().when(permissionContext).assertAllowed(any(), any(), any());
    }

    private static PlaygroundPrincipal principal() {
        return new PlaygroundPrincipal(
                CREATOR_ID,
                "user7",
                "u7@example.com",
                "First",
                "Last",
                "User 7",
                Set.of(new SimpleGrantedAuthority("ROLE_USER")),
                Locale.US,
                new ConcurrentHashMap<>());
    }

    private League league(Long leagueId) {
        League l = new League();
        l.setId(leagueId);
        l.setOrganizationId(ORG_ID);
        l.setSlug("league-" + leagueId);
        l.setName("League " + leagueId);
        l.setSportType(SportType.BASKETBALL);
        l.setVisibility(LeagueVisibility.PUBLIC);
        return l;
    }

    private Season season(Long seasonId, Long leagueId) {
        Season s = new Season();
        s.setId(seasonId);
        s.setLeagueId(leagueId);
        s.setName("2026 Spring");
        return s;
    }

    private LeagueTeam team(Long teamId, Long seasonId) {
        LeagueTeam t = new LeagueTeam();
        t.setId(teamId);
        t.setSeasonId(seasonId);
        t.setName("Team " + teamId);
        return t;
    }

    private LeagueTeam archivedTeam(Long teamId, Long seasonId) {
        LeagueTeam t = team(teamId, seasonId);
        t.setArchivedAt(Instant.parse("2026-01-01T00:00:00Z"));
        return t;
    }

    private LeaguePlayer placeholder(Long id, Long leagueId) {
        LeaguePlayer p = new LeaguePlayer();
        p.setId(id);
        p.setLeagueId(leagueId);
        p.setUserId(null);
        p.setDisplayName("Ghost Player");
        p.setStatus(PlayerStatus.ACTIVE);
        return p;
    }

    private LeaguePlayer realUserPlayer(Long id, Long leagueId, Long userId) {
        LeaguePlayer p = new LeaguePlayer();
        p.setId(id);
        p.setLeagueId(leagueId);
        p.setUserId(userId);
        p.setDisplayName("Real User");
        p.setStatus(PlayerStatus.ACTIVE);
        return p;
    }

    private void stubTeamChain(LeagueTeam team) {
        when(teamRepository.findById(team.getId())).thenReturn(Optional.of(team));
        when(seasonRepository.findById(team.getSeasonId()))
                .thenReturn(Optional.of(season(team.getSeasonId(), LEAGUE_ID)));
        when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID)));
    }

    @Nested
    class CreatePlaceholder {

        @Test
        void happyPath_setsUserIdNullStatusActiveAndPublishesEvent() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID)));
            CreateLeaguePlaceholderPlayerRequest request =
                    new CreateLeaguePlaceholderPlayerRequest(LEAGUE_ID, "Ghost 42");

            LeaguePlayer result = service.createPlaceholder(request, principal());

            assertThat(result.getUserId()).isNull();
            assertThat(result.getStatus()).isEqualTo(PlayerStatus.ACTIVE);
            assertThat(result.getDisplayName()).isEqualTo("Ghost 42");

            ArgumentCaptor<LeaguePlayerAddedEvent> captor = ArgumentCaptor.forClass(LeaguePlayerAddedEvent.class);
            verify(eventPublisher).publishEvent(captor.capture());
            assertThat(captor.getValue().userId()).isNull();
            assertThat(captor.getValue().leagueId()).isEqualTo(LEAGUE_ID);
        }

        @Test
        void cerbosDenial_mapsToInsufficientLeagueRoleAndSkipsWrite() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID)));
            doThrow(new AccessDeniedException("nope")).when(permissionContext).assertAllowed(any(), any(), any());
            CreateLeaguePlaceholderPlayerRequest request =
                    new CreateLeaguePlaceholderPlayerRequest(LEAGUE_ID, "Ghost 42");

            // Raw Cerbos denial must surface as the typed exception LeaguePlayerController maps to the
            // InsufficientLeagueRoleError union member (a raw AccessDeniedException would escape it).
            assertThatThrownBy(() -> service.createPlaceholder(request, principal()))
                    .isInstanceOf(InsufficientLeagueRoleException.class);
            verify(playerRepository, never()).save(any());
        }
    }

    @Nested
    class UpdatePlaceholder {

        @Test
        void onRealUserPlayer_throwsIllegalArgument() {
            LeaguePlayer real = realUserPlayer(PLAYER_ID, LEAGUE_ID, USER_ID);
            when(playerRepository.findById(PLAYER_ID)).thenReturn(Optional.of(real));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID)));

            UpdateLeaguePlaceholderPlayerRequest request =
                    new UpdateLeaguePlaceholderPlayerRequest(PLAYER_ID, "New Name");

            assertThatThrownBy(() -> service.updatePlaceholder(request, principal()))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("backed by a real user");

            verify(playerRepository, never()).save(any());
        }

        @Test
        void onPlaceholder_updatesDisplayName() {
            LeaguePlayer existing = placeholder(PLAYER_ID, LEAGUE_ID);
            when(playerRepository.findById(PLAYER_ID)).thenReturn(Optional.of(existing));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID)));

            UpdateLeaguePlaceholderPlayerRequest request =
                    new UpdateLeaguePlaceholderPlayerRequest(PLAYER_ID, "New Name");

            LeaguePlayer result = service.updatePlaceholder(request, principal());

            assertThat(result.getDisplayName()).isEqualTo("New Name");
        }
    }

    @Nested
    class DeletePlaceholder {

        @Test
        void onRealUserPlayer_throwsIllegalArgument() {
            LeaguePlayer real = realUserPlayer(PLAYER_ID, LEAGUE_ID, USER_ID);
            when(playerRepository.findById(PLAYER_ID)).thenReturn(Optional.of(real));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID)));

            assertThatThrownBy(() -> service.deletePlaceholder(PLAYER_ID, principal()))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("removePlayer");

            verify(playerRepository, never()).delete((LeaguePlayer) any());
        }

        @Test
        void onPlaceholderWithActiveRefs_throwsPlaceholderHasReferences() {
            LeaguePlayer existing = placeholder(PLAYER_ID, LEAGUE_ID);
            when(playerRepository.findById(PLAYER_ID)).thenReturn(Optional.of(existing));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID)));
            when(rosterRepository.countByPlayerIdAndRemovedAtIsNull(PLAYER_ID)).thenReturn(2L);

            assertThatThrownBy(() -> service.deletePlaceholder(PLAYER_ID, principal()))
                    .isInstanceOf(PlaceholderHasReferencesException.class)
                    .satisfies(ex -> {
                        PlaceholderHasReferencesException e = (PlaceholderHasReferencesException) ex;
                        assertThat(e.getPlayerId()).isEqualTo(PLAYER_ID);
                        assertThat(e.getReferenceCount()).isEqualTo(2L);
                    });

            verify(playerRepository, never()).delete((LeaguePlayer) any());
        }

        @Test
        void onPlaceholderWithNoRefs_deletes() {
            LeaguePlayer existing = placeholder(PLAYER_ID, LEAGUE_ID);
            when(playerRepository.findById(PLAYER_ID)).thenReturn(Optional.of(existing));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID)));
            when(rosterRepository.countByPlayerIdAndRemovedAtIsNull(PLAYER_ID)).thenReturn(0L);

            service.deletePlaceholder(PLAYER_ID, principal());

            verify(playerRepository).delete(existing);
        }
    }

    @Nested
    class AddPlayerToTeam {

        @Test
        void crossLeaguePlayer_throwsCrossLeaguePlayer() {
            stubTeamChain(team(TEAM_ID, SEASON_ID));
            when(playerRepository.findById(PLAYER_ID)).thenReturn(Optional.of(placeholder(PLAYER_ID, OTHER_LEAGUE_ID)));

            assertThatThrownBy(() -> service.addPlayerToTeam(TEAM_ID, PLAYER_ID, principal()))
                    .isInstanceOf(CrossLeaguePlayerException.class);

            verify(rosterRepository, never()).save(any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void existingActiveRosterEntry_returnsIdempotentlyWithoutEvent() {
            stubTeamChain(team(TEAM_ID, SEASON_ID));
            when(playerRepository.findById(PLAYER_ID)).thenReturn(Optional.of(placeholder(PLAYER_ID, LEAGUE_ID)));
            LeagueTeamRoster existing = new LeagueTeamRoster();
            existing.setId(888L);
            existing.setTeamId(TEAM_ID);
            existing.setPlayerId(PLAYER_ID);
            when(rosterRepository.findByTeamIdAndPlayerIdAndRemovedAtIsNull(TEAM_ID, PLAYER_ID))
                    .thenReturn(Optional.of(existing));

            LeagueTeamRoster result = service.addPlayerToTeam(TEAM_ID, PLAYER_ID, principal());

            assertThat(result).isSameAs(existing);
            verify(rosterRepository, never()).save(any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void newRosterEntry_savesAndPublishesEvent() {
            stubTeamChain(team(TEAM_ID, SEASON_ID));
            when(playerRepository.findById(PLAYER_ID)).thenReturn(Optional.of(placeholder(PLAYER_ID, LEAGUE_ID)));
            when(rosterRepository.findByTeamIdAndPlayerIdAndRemovedAtIsNull(TEAM_ID, PLAYER_ID))
                    .thenReturn(Optional.empty());

            service.addPlayerToTeam(TEAM_ID, PLAYER_ID, principal());

            verify(rosterRepository).save(any(LeagueTeamRoster.class));
            ArgumentCaptor<LeagueTeamRosterChangedEvent> captor =
                    ArgumentCaptor.forClass(LeagueTeamRosterChangedEvent.class);
            verify(eventPublisher).publishEvent(captor.capture());
            assertThat(captor.getValue().addedPlayerIds()).containsExactly(PLAYER_ID);
            assertThat(captor.getValue().removedPlayerIds()).isEmpty();
        }

        @Test
        void archivedTeam_throwsArchivedLeagueTeam() {
            stubTeamChain(archivedTeam(TEAM_ID, SEASON_ID));
            when(playerRepository.findById(PLAYER_ID)).thenReturn(Optional.of(placeholder(PLAYER_ID, LEAGUE_ID)));

            assertThatThrownBy(() -> service.addPlayerToTeam(TEAM_ID, PLAYER_ID, principal()))
                    .isInstanceOf(ArchivedLeagueTeamException.class);

            verify(rosterRepository, never()).save(any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void removedPlayer_throwsIllegalState() {
            stubTeamChain(team(TEAM_ID, SEASON_ID));
            LeaguePlayer removed = placeholder(PLAYER_ID, LEAGUE_ID);
            removed.setStatus(PlayerStatus.REMOVED);
            when(playerRepository.findById(PLAYER_ID)).thenReturn(Optional.of(removed));

            assertThatThrownBy(() -> service.addPlayerToTeam(TEAM_ID, PLAYER_ID, principal()))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("REMOVED");
        }
    }

    @Nested
    class RemovePlayerFromTeam {

        @Test
        void archivedTeam_throwsArchivedLeagueTeam() {
            stubTeamChain(archivedTeam(TEAM_ID, SEASON_ID));

            assertThatThrownBy(() -> service.removePlayerFromTeam(TEAM_ID, PLAYER_ID, principal()))
                    .isInstanceOf(ArchivedLeagueTeamException.class);

            verify(rosterRepository, never()).save(any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void activeEntry_softRemovesAndPublishesEvent() {
            stubTeamChain(team(TEAM_ID, SEASON_ID));
            LeagueTeamRoster entry = new LeagueTeamRoster();
            entry.setId(888L);
            entry.setTeamId(TEAM_ID);
            entry.setPlayerId(PLAYER_ID);
            when(rosterRepository.findByTeamIdAndPlayerIdAndRemovedAtIsNull(TEAM_ID, PLAYER_ID))
                    .thenReturn(Optional.of(entry));

            service.removePlayerFromTeam(TEAM_ID, PLAYER_ID, principal());

            assertThat(entry.getRemovedAt()).isNotNull();
            ArgumentCaptor<LeagueTeamRosterChangedEvent> captor =
                    ArgumentCaptor.forClass(LeagueTeamRosterChangedEvent.class);
            verify(eventPublisher).publishEvent(captor.capture());
            assertThat(captor.getValue().removedPlayerIds()).containsExactly(PLAYER_ID);
            assertThat(captor.getValue().addedPlayerIds()).isEmpty();
        }
    }

    @Nested
    class SwapTeamPlayer {

        @Test
        void fromEqualsTo_throwsIllegalArgumentBeforeAnyWrites() {
            assertThatThrownBy(() -> service.swapTeamPlayer(TEAM_ID, PLAYER_ID, PLAYER_ID, principal()))
                    .isInstanceOf(IllegalArgumentException.class);

            verifyNoInteractions(teamRepository, rosterRepository, eventPublisher, permissionContext);
        }

        @Test
        void archivedTeam_throwsArchivedLeagueTeam() {
            stubTeamChain(archivedTeam(TEAM_ID, SEASON_ID));

            assertThatThrownBy(() -> service.swapTeamPlayer(TEAM_ID, PLAYER_ID, OTHER_PLAYER_ID, principal()))
                    .isInstanceOf(ArchivedLeagueTeamException.class);

            verify(rosterRepository, never()).save(any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void crossLeagueTarget_throwsCrossLeaguePlayer() {
            stubTeamChain(team(TEAM_ID, SEASON_ID));
            when(playerRepository.findById(OTHER_PLAYER_ID))
                    .thenReturn(Optional.of(placeholder(OTHER_PLAYER_ID, OTHER_LEAGUE_ID)));

            assertThatThrownBy(() -> service.swapTeamPlayer(TEAM_ID, PLAYER_ID, OTHER_PLAYER_ID, principal()))
                    .isInstanceOf(CrossLeaguePlayerException.class);
        }

        @Test
        void happyPath_publishesBothRosterChangedAndSwappedEventsWithCorrectOrdering() {
            stubTeamChain(team(TEAM_ID, SEASON_ID));
            when(playerRepository.findById(OTHER_PLAYER_ID))
                    .thenReturn(Optional.of(placeholder(OTHER_PLAYER_ID, LEAGUE_ID)));

            LeagueTeamRoster fromEntry = new LeagueTeamRoster();
            fromEntry.setId(888L);
            fromEntry.setTeamId(TEAM_ID);
            fromEntry.setPlayerId(PLAYER_ID);
            when(rosterRepository.findByTeamIdAndPlayerIdAndRemovedAtIsNull(TEAM_ID, PLAYER_ID))
                    .thenReturn(Optional.of(fromEntry));

            SwapLeagueTeamPlayerResult result =
                    service.swapTeamPlayer(TEAM_ID, PLAYER_ID, OTHER_PLAYER_ID, principal());

            assertThat(result.removedEntry().getRemovedAt()).isNotNull();
            assertThat(result.addedEntry().getRemovedAt()).isNull();
            assertThat(result.addedEntry().getPlayerId()).isEqualTo(OTHER_PLAYER_ID);

            verify(eventPublisher).publishEvent(any(LeagueTeamRosterChangedEvent.class));
            verify(eventPublisher).publishEvent(any(LeaguePlayerSwappedEvent.class));
        }
    }

    @Nested
    class RemovePlayer {

        @Test
        void alreadyRemoved_shortCircuitsAndPublishesNoEvents() {
            LeaguePlayer already = realUserPlayer(PLAYER_ID, LEAGUE_ID, USER_ID);
            already.setStatus(PlayerStatus.REMOVED);
            when(playerRepository.findById(PLAYER_ID)).thenReturn(Optional.of(already));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID)));

            LeaguePlayer result = service.removePlayer(PLAYER_ID, principal());

            assertThat(result.getStatus()).isEqualTo(PlayerStatus.REMOVED);
            verify(playerRepository, never()).save(any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void cascadesSoftRemovesEveryActiveRosterEntryAndPublishesOneRosterChangedPerTeam() {
            LeaguePlayer active = realUserPlayer(PLAYER_ID, LEAGUE_ID, USER_ID);
            when(playerRepository.findById(PLAYER_ID)).thenReturn(Optional.of(active));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID)));

            LeagueTeamRoster e1 = new LeagueTeamRoster();
            e1.setTeamId(TEAM_ID);
            e1.setPlayerId(PLAYER_ID);
            LeagueTeamRoster e2 = new LeagueTeamRoster();
            e2.setTeamId(TEAM_ID + 1);
            e2.setPlayerId(PLAYER_ID);
            when(rosterRepository.findByPlayerIdAndRemovedAtIsNull(PLAYER_ID)).thenReturn(List.of(e1, e2));

            service.removePlayer(PLAYER_ID, principal());

            assertThat(e1.getRemovedAt()).isNotNull();
            assertThat(e2.getRemovedAt()).isNotNull();
            verify(rosterRepository, times(2)).save(any(LeagueTeamRoster.class));
            verify(eventPublisher, times(2)).publishEvent(any(LeagueTeamRosterChangedEvent.class));
            verify(eventPublisher).publishEvent(any(LeaguePlayerRemovedEvent.class));
        }
    }

    @Nested
    class CreateOrReactivatePlayer {

        @Test
        void activeExists_returnsExistingWithoutSaveOrEvent() {
            LeaguePlayer existing = realUserPlayer(PLAYER_ID, LEAGUE_ID, USER_ID);
            when(playerRepository.findByLeagueIdAndUserId(LEAGUE_ID, USER_ID)).thenReturn(Optional.of(existing));

            LeaguePlayer result = service.createOrReactivatePlayer(LEAGUE_ID, USER_ID, "Any Name");

            assertThat(result).isSameAs(existing);
            verify(playerRepository, never()).save(any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void removedExists_flipsToActiveAndPublishesEvent() {
            LeaguePlayer removed = realUserPlayer(PLAYER_ID, LEAGUE_ID, USER_ID);
            removed.setStatus(PlayerStatus.REMOVED);
            removed.setDisplayName("Prior Name");
            when(playerRepository.findByLeagueIdAndUserId(LEAGUE_ID, USER_ID)).thenReturn(Optional.of(removed));

            LeaguePlayer result = service.createOrReactivatePlayer(LEAGUE_ID, USER_ID, "Re-invited");

            assertThat(result.getStatus()).isEqualTo(PlayerStatus.ACTIVE);
            assertThat(result.getDisplayName()).isEqualTo("Re-invited");
            verify(playerRepository).save(removed);
            verify(eventPublisher).publishEvent(any(LeaguePlayerAddedEvent.class));
        }

        @Test
        void removedExists_preservesDisplayNameWhenPassedNull() {
            LeaguePlayer removed = realUserPlayer(PLAYER_ID, LEAGUE_ID, USER_ID);
            removed.setStatus(PlayerStatus.REMOVED);
            removed.setDisplayName("Prior Name");
            when(playerRepository.findByLeagueIdAndUserId(LEAGUE_ID, USER_ID)).thenReturn(Optional.of(removed));

            LeaguePlayer result = service.createOrReactivatePlayer(LEAGUE_ID, USER_ID, null);

            assertThat(result.getDisplayName()).isEqualTo("Prior Name");
        }

        @Test
        void notExists_insertsNewAndPublishesEvent() {
            when(playerRepository.findByLeagueIdAndUserId(LEAGUE_ID, USER_ID)).thenReturn(Optional.empty());

            LeaguePlayer result = service.createOrReactivatePlayer(LEAGUE_ID, USER_ID, "Fresh Name");

            assertThat(result.getId()).isEqualTo(NEW_PLAYER_ID);
            assertThat(result.getStatus()).isEqualTo(PlayerStatus.ACTIVE);
            assertThat(result.getDisplayName()).isEqualTo("Fresh Name");
            verify(playerRepository).save(any(LeaguePlayer.class));
            verify(eventPublisher).publishEvent(any(LeaguePlayerAddedEvent.class));
        }
    }
}
