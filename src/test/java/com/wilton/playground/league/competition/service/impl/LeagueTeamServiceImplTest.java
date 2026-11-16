package com.wilton.playground.league.competition.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.LeagueTeamRoster;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.event.LeagueTeamCaptainChangedEvent;
import com.wilton.playground.league.competition.event.LeagueTeamCreatedEvent;
import com.wilton.playground.league.competition.event.LeagueTeamDeletedEvent;
import com.wilton.playground.league.competition.event.LeagueTeamRosterChangedEvent;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRosterRepository;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.competition.service.LeagueMembershipService;
import com.wilton.playground.league.competition.service.dto.CopyTeamsRequest;
import com.wilton.playground.league.competition.service.dto.CopyTeamsResult;
import com.wilton.playground.league.competition.service.dto.CreateLeagueTeamRequest;
import com.wilton.playground.league.competition.service.dto.DeleteLeagueTeamResult;
import com.wilton.playground.league.competition.service.dto.UpdateLeagueTeamRequest;
import com.wilton.playground.league.exception.CaptainNotRosteredException;
import com.wilton.playground.league.exception.CrossLeaguePlayerException;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.SeasonNotFoundException;
import com.wilton.playground.league.exception.StaleWriteException;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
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
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class LeagueTeamServiceImplTest {

    private static final Long CREATOR_ID = 7L;
    private static final Long ORG_ID = 42L;
    private static final Long LEAGUE_ID = 100L;
    private static final Long OTHER_LEAGUE_ID = 200L;
    private static final Long SEASON_ID = 10L;
    private static final Long SOURCE_SEASON_ID = 11L;
    private static final Long TEAM_ID = 50L;
    private static final Long NEW_TEAM_ID = 51L;
    private static final Long CAPTAIN_USER_ID = 500L;

    @Mock
    private LeagueTeamRepository teamRepository;

    @Mock
    private LeagueTeamRosterRepository rosterRepository;

    @Mock
    private SeasonRepository seasonRepository;

    @Mock
    private LeagueRepository leagueRepository;

    @Mock
    private TeamInstanceRepository teamInstanceRepository;

    @Mock
    private LeaguePermissionContext permissionContext;

    @Mock
    private LeagueMembershipService leagueMembershipService;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private OwnerArchiveGate ownerArchiveGate;

    private LeagueTeamServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new LeagueTeamServiceImpl(
                teamRepository,
                rosterRepository,
                seasonRepository,
                leagueRepository,
                teamInstanceRepository,
                permissionContext,
                leagueMembershipService,
                eventPublisher,
                ownerArchiveGate);
        when(teamRepository.save(any(LeagueTeam.class))).thenAnswer(inv -> {
            LeagueTeam team = inv.getArgument(0);
            if (team.getId() == null) {
                team.setId(NEW_TEAM_ID);
            }
            return team;
        });
        when(rosterRepository.save(any(LeagueTeamRoster.class))).thenAnswer(inv -> inv.getArgument(0));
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

    private Season season(Long seasonId, Long leagueId) {
        Season s = new Season();
        s.setId(seasonId);
        s.setLeagueId(leagueId);
        s.setName("2026 Spring");
        return s;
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

    private LeagueTeam team(Long teamId, Long seasonId) {
        LeagueTeam t = new LeagueTeam();
        t.setId(teamId);
        t.setSeasonId(seasonId);
        t.setName("Team " + teamId);
        t.setColor("blue");
        return t;
    }

    @Nested
    class CreateTeam {

        @Test
        void happyPath_savesTeamAndPublishesCreatedEvent() {
            when(seasonRepository.findById(SEASON_ID)).thenReturn(Optional.of(season(SEASON_ID, LEAGUE_ID)));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID)));

            CreateLeagueTeamRequest request = new CreateLeagueTeamRequest(SEASON_ID, "Reds", "red");

            LeagueTeam result = service.createTeam(request, principal());

            assertThat(result.getId()).isEqualTo(NEW_TEAM_ID);
            assertThat(result.getSeasonId()).isEqualTo(SEASON_ID);
            assertThat(result.getName()).isEqualTo("Reds");
            assertThat(result.getColor()).isEqualTo("red");

            ArgumentCaptor<LeagueTeamCreatedEvent> captor = ArgumentCaptor.forClass(LeagueTeamCreatedEvent.class);
            verify(eventPublisher).publishEvent(captor.capture());
            LeagueTeamCreatedEvent event = captor.getValue();
            assertThat(event.teamId()).isEqualTo(NEW_TEAM_ID);
            assertThat(event.seasonId()).isEqualTo(SEASON_ID);
            assertThat(event.leagueId()).isEqualTo(LEAGUE_ID);
            assertThat(event.createdById()).isEqualTo(CREATOR_ID);
        }

        @Test
        void seasonMissing_throwsSeasonNotFound() {
            when(seasonRepository.findById(SEASON_ID)).thenReturn(Optional.empty());

            CreateLeagueTeamRequest request = new CreateLeagueTeamRequest(SEASON_ID, "Reds", "red");

            assertThatThrownBy(() -> service.createTeam(request, principal()))
                    .isInstanceOf(SeasonNotFoundException.class);

            verify(teamRepository, never()).save(any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void cerbosDenial_mapsToInsufficientLeagueRoleAndSkipsWrite() {
            when(seasonRepository.findById(SEASON_ID)).thenReturn(Optional.of(season(SEASON_ID, LEAGUE_ID)));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID)));
            doThrow(new AccessDeniedException("nope"))
                    .when(permissionContext)
                    .assertAllowed(any(), any(), eq(PlaygroundResourceAction.CREATE));

            CreateLeagueTeamRequest request = new CreateLeagueTeamRequest(SEASON_ID, "Reds", "red");

            // The service wraps the Cerbos denial into the typed exception the controller maps to the
            // InsufficientLeagueRoleError union member (raw AccessDeniedException would escape it).
            assertThatThrownBy(() -> service.createTeam(request, principal()))
                    .isInstanceOf(InsufficientLeagueRoleException.class);

            verify(teamRepository, never()).save(any());
            verify(eventPublisher, never()).publishEvent(any());
        }
    }

    @Nested
    class UpdateTeam {

        @Test
        void expectedVersionMismatch_throwsStaleWrite() {
            LeagueTeam existing = team(TEAM_ID, SEASON_ID);
            existing.setVersion(3L);
            when(teamRepository.findById(TEAM_ID)).thenReturn(Optional.of(existing));
            when(seasonRepository.findById(SEASON_ID)).thenReturn(Optional.of(season(SEASON_ID, LEAGUE_ID)));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID)));

            UpdateLeagueTeamRequest request = new UpdateLeagueTeamRequest(TEAM_ID, "NewName", null, 2L);

            assertThatThrownBy(() -> service.updateTeam(request, principal())).isInstanceOf(StaleWriteException.class);

            verify(teamRepository, never()).save(any());
        }

        @Test
        void optimisticLockingThrownBySave_isWrappedAsStaleWrite() {
            LeagueTeam existing = team(TEAM_ID, SEASON_ID);
            existing.setVersion(3L);
            when(teamRepository.findById(TEAM_ID)).thenReturn(Optional.of(existing));
            when(seasonRepository.findById(SEASON_ID)).thenReturn(Optional.of(season(SEASON_ID, LEAGUE_ID)));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID)));
            when(teamRepository.save(any(LeagueTeam.class)))
                    .thenThrow(new ObjectOptimisticLockingFailureException(LeagueTeam.class, TEAM_ID));

            UpdateLeagueTeamRequest request = new UpdateLeagueTeamRequest(TEAM_ID, "NewName", null, 3L);

            assertThatThrownBy(() -> service.updateTeam(request, principal())).isInstanceOf(StaleWriteException.class);
        }
    }

    @Nested
    class SetCaptain {

        @Test
        void nonRosteredUser_throwsCaptainNotRostered() {
            LeagueTeam existing = team(TEAM_ID, SEASON_ID);
            when(teamRepository.findById(TEAM_ID)).thenReturn(Optional.of(existing));
            when(seasonRepository.findById(SEASON_ID)).thenReturn(Optional.of(season(SEASON_ID, LEAGUE_ID)));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID)));
            when(rosterRepository.existsActiveRosterByTeamIdAndUserId(TEAM_ID, CAPTAIN_USER_ID))
                    .thenReturn(false);

            assertThatThrownBy(() -> service.setCaptain(TEAM_ID, CAPTAIN_USER_ID, principal()))
                    .isInstanceOf(CaptainNotRosteredException.class);

            verify(teamRepository, never()).save(any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void nullUserId_unsetsCaptainAndPublishesEvent() {
            LeagueTeam existing = team(TEAM_ID, SEASON_ID);
            existing.setCaptainUserId(CAPTAIN_USER_ID);
            when(teamRepository.findById(TEAM_ID)).thenReturn(Optional.of(existing));
            when(seasonRepository.findById(SEASON_ID)).thenReturn(Optional.of(season(SEASON_ID, LEAGUE_ID)));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID)));

            LeagueTeam result = service.setCaptain(TEAM_ID, null, principal());

            assertThat(result.getCaptainUserId()).isNull();
            verify(rosterRepository, never()).existsActiveRosterByTeamIdAndUserId(anyLong(), anyLong());

            ArgumentCaptor<LeagueTeamCaptainChangedEvent> captor =
                    ArgumentCaptor.forClass(LeagueTeamCaptainChangedEvent.class);
            verify(eventPublisher).publishEvent(captor.capture());
            assertThat(captor.getValue().previousCaptainUserId()).isEqualTo(CAPTAIN_USER_ID);
            assertThat(captor.getValue().newCaptainUserId()).isNull();
        }

        @Test
        void sameCaptain_skipsSaveAndEventAsNoOp() {
            LeagueTeam existing = team(TEAM_ID, SEASON_ID);
            existing.setCaptainUserId(CAPTAIN_USER_ID);
            when(teamRepository.findById(TEAM_ID)).thenReturn(Optional.of(existing));
            when(seasonRepository.findById(SEASON_ID)).thenReturn(Optional.of(season(SEASON_ID, LEAGUE_ID)));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID)));
            when(rosterRepository.existsActiveRosterByTeamIdAndUserId(TEAM_ID, CAPTAIN_USER_ID))
                    .thenReturn(true);

            service.setCaptain(TEAM_ID, CAPTAIN_USER_ID, principal());

            verify(teamRepository, never()).save(any());
            verify(eventPublisher, never()).publishEvent(any());
        }
    }

    @Nested
    class DeleteTeam {

        @Test
        void noGameRefs_hardDeletesAndPublishesHardDeletedEvent() {
            LeagueTeam existing = team(TEAM_ID, SEASON_ID);
            when(teamRepository.findById(TEAM_ID)).thenReturn(Optional.of(existing));
            when(seasonRepository.findById(SEASON_ID)).thenReturn(Optional.of(season(SEASON_ID, LEAGUE_ID)));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID)));
            when(teamInstanceRepository.countBySourceTeamId(TEAM_ID)).thenReturn(0L);

            DeleteLeagueTeamResult result = service.deleteTeam(TEAM_ID, principal());

            assertThat(result).isInstanceOf(DeleteLeagueTeamResult.HardDeleted.class);
            assertThat(((DeleteLeagueTeamResult.HardDeleted) result).teamId()).isEqualTo(TEAM_ID);
            verify(teamRepository).delete(existing);

            ArgumentCaptor<LeagueTeamDeletedEvent> captor = ArgumentCaptor.forClass(LeagueTeamDeletedEvent.class);
            verify(eventPublisher).publishEvent(captor.capture());
            assertThat(captor.getValue().hardDeleted()).isTrue();
        }

        @Test
        void withGameRefs_archivesAndPublishesArchivedEvent() {
            LeagueTeam existing = team(TEAM_ID, SEASON_ID);
            when(teamRepository.findById(TEAM_ID)).thenReturn(Optional.of(existing));
            when(seasonRepository.findById(SEASON_ID)).thenReturn(Optional.of(season(SEASON_ID, LEAGUE_ID)));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID)));
            when(teamInstanceRepository.countBySourceTeamId(TEAM_ID)).thenReturn(3L);

            DeleteLeagueTeamResult result = service.deleteTeam(TEAM_ID, principal());

            assertThat(result).isInstanceOf(DeleteLeagueTeamResult.Archived.class);
            assertThat(((DeleteLeagueTeamResult.Archived) result).team().getArchivedAt())
                    .isNotNull();
            verify(teamRepository, never()).delete(any(LeagueTeam.class));
            verify(teamRepository).save(existing);

            ArgumentCaptor<LeagueTeamDeletedEvent> captor = ArgumentCaptor.forClass(LeagueTeamDeletedEvent.class);
            verify(eventPublisher).publishEvent(captor.capture());
            assertThat(captor.getValue().hardDeleted()).isFalse();
        }

        @Test
        void alreadyArchived_isIdempotentAndSkipsSaveAndEvent() {
            LeagueTeam existing = team(TEAM_ID, SEASON_ID);
            existing.setArchivedAt(java.time.Instant.parse("2026-01-01T00:00:00Z"));
            when(teamRepository.findById(TEAM_ID)).thenReturn(Optional.of(existing));
            when(seasonRepository.findById(SEASON_ID)).thenReturn(Optional.of(season(SEASON_ID, LEAGUE_ID)));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID)));
            when(teamInstanceRepository.countBySourceTeamId(TEAM_ID)).thenReturn(3L);

            DeleteLeagueTeamResult result = service.deleteTeam(TEAM_ID, principal());

            assertThat(result).isInstanceOf(DeleteLeagueTeamResult.Archived.class);
            verify(teamRepository, never()).save(any());
            verify(teamRepository, never()).delete(any(LeagueTeam.class));
            verify(eventPublisher, never()).publishEvent(any());
        }
    }

    @Nested
    class CopyTeamsFromPreviousSeason {

        @Test
        void dryRun_returnsPreviewsWithoutWritingOrPublishing() {
            Season source = season(SOURCE_SEASON_ID, LEAGUE_ID);
            Season target = season(SEASON_ID, LEAGUE_ID);
            when(seasonRepository.findById(SEASON_ID)).thenReturn(Optional.of(target));
            when(seasonRepository.findById(SOURCE_SEASON_ID)).thenReturn(Optional.of(source));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID)));

            LeagueTeam src1 = team(TEAM_ID, SOURCE_SEASON_ID);
            src1.setCaptainUserId(CAPTAIN_USER_ID);
            when(teamRepository.findBySeasonIdAndArchivedAtIsNull(SOURCE_SEASON_ID))
                    .thenReturn(List.of(src1));

            LeagueTeamRoster rosterEntry = new LeagueTeamRoster();
            rosterEntry.setTeamId(TEAM_ID);
            rosterEntry.setPlayerId(999L);
            when(rosterRepository.findByTeamIdAndRemovedAtIsNull(TEAM_ID)).thenReturn(List.of(rosterEntry));

            CopyTeamsRequest request = new CopyTeamsRequest(SOURCE_SEASON_ID, SEASON_ID, null, true, true);

            CopyTeamsResult result = service.copyTeamsFromPreviousSeason(request, principal());

            assertThat(result).isInstanceOf(CopyTeamsResult.Planned.class);
            List<CopyTeamsResult.Preview> previews = ((CopyTeamsResult.Planned) result).previews();
            assertThat(previews).hasSize(1);
            assertThat(previews.getFirst().sourceTeamId()).isEqualTo(TEAM_ID);
            assertThat(previews.getFirst().captainUserId()).isEqualTo(CAPTAIN_USER_ID);
            assertThat(previews.getFirst().rosterPlayerIds()).containsExactly(999L);

            verify(teamRepository, never()).save(any());
            verify(rosterRepository, never()).save(any());
            verifyNoInteractions(eventPublisher);
        }

        @Test
        void applied_withCarryCaptains_copiesRosterAndCaptainWhenStillRostered() {
            Season source = season(SOURCE_SEASON_ID, LEAGUE_ID);
            Season target = season(SEASON_ID, LEAGUE_ID);
            when(seasonRepository.findById(SEASON_ID)).thenReturn(Optional.of(target));
            when(seasonRepository.findById(SOURCE_SEASON_ID)).thenReturn(Optional.of(source));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID)));

            LeagueTeam src1 = team(TEAM_ID, SOURCE_SEASON_ID);
            src1.setCaptainUserId(CAPTAIN_USER_ID);
            when(teamRepository.findBySeasonIdAndArchivedAtIsNull(SOURCE_SEASON_ID))
                    .thenReturn(List.of(src1));

            LeagueTeamRoster rosterEntry = new LeagueTeamRoster();
            rosterEntry.setTeamId(TEAM_ID);
            rosterEntry.setPlayerId(999L);
            when(rosterRepository.findByTeamIdAndRemovedAtIsNull(TEAM_ID)).thenReturn(List.of(rosterEntry));
            when(rosterRepository.existsActiveRosterByTeamIdAndUserId(NEW_TEAM_ID, CAPTAIN_USER_ID))
                    .thenReturn(true);

            CopyTeamsRequest request = new CopyTeamsRequest(SOURCE_SEASON_ID, SEASON_ID, null, true, false);

            CopyTeamsResult result = service.copyTeamsFromPreviousSeason(request, principal());

            assertThat(result).isInstanceOf(CopyTeamsResult.Applied.class);
            List<LeagueTeam> created = ((CopyTeamsResult.Applied) result).createdTeams();
            assertThat(created).hasSize(1);
            assertThat(created.getFirst().getCaptainUserId()).isEqualTo(CAPTAIN_USER_ID);

            verify(rosterRepository).save(any(LeagueTeamRoster.class));
            verify(eventPublisher).publishEvent(any(LeagueTeamCreatedEvent.class));
            verify(eventPublisher).publishEvent(any(LeagueTeamRosterChangedEvent.class));
            verify(eventPublisher).publishEvent(any(LeagueTeamCaptainChangedEvent.class));
        }

        @Test
        void applied_withCarryCaptainsButCaptainNotRostered_skipsCaptainCarry() {
            Season source = season(SOURCE_SEASON_ID, LEAGUE_ID);
            Season target = season(SEASON_ID, LEAGUE_ID);
            when(seasonRepository.findById(SEASON_ID)).thenReturn(Optional.of(target));
            when(seasonRepository.findById(SOURCE_SEASON_ID)).thenReturn(Optional.of(source));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID)));

            LeagueTeam src1 = team(TEAM_ID, SOURCE_SEASON_ID);
            src1.setCaptainUserId(CAPTAIN_USER_ID);
            when(teamRepository.findBySeasonIdAndArchivedAtIsNull(SOURCE_SEASON_ID))
                    .thenReturn(List.of(src1));
            when(rosterRepository.findByTeamIdAndRemovedAtIsNull(TEAM_ID)).thenReturn(List.of());
            when(rosterRepository.existsActiveRosterByTeamIdAndUserId(NEW_TEAM_ID, CAPTAIN_USER_ID))
                    .thenReturn(false);

            CopyTeamsRequest request = new CopyTeamsRequest(SOURCE_SEASON_ID, SEASON_ID, null, true, false);

            CopyTeamsResult result = service.copyTeamsFromPreviousSeason(request, principal());

            assertThat(result).isInstanceOf(CopyTeamsResult.Applied.class);
            List<LeagueTeam> created = ((CopyTeamsResult.Applied) result).createdTeams();
            assertThat(created.getFirst().getCaptainUserId()).isNull();
            verify(eventPublisher, never()).publishEvent(any(LeagueTeamCaptainChangedEvent.class));
        }

        @Test
        void crossLeagueSourceAndTarget_throwsCrossLeaguePlayerAfterAuth() {
            Season target = season(SEASON_ID, LEAGUE_ID);
            Season sourceOtherLeague = season(SOURCE_SEASON_ID, OTHER_LEAGUE_ID);
            when(seasonRepository.findById(SEASON_ID)).thenReturn(Optional.of(target));
            when(seasonRepository.findById(SOURCE_SEASON_ID)).thenReturn(Optional.of(sourceOtherLeague));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID)));

            CopyTeamsRequest request = new CopyTeamsRequest(SOURCE_SEASON_ID, SEASON_ID, null, false, false);

            assertThatThrownBy(() -> service.copyTeamsFromPreviousSeason(request, principal()))
                    .isInstanceOf(CrossLeaguePlayerException.class);

            verify(permissionContext).assertAllowed(any(), any(), eq(PlaygroundResourceAction.CREATE));
            verify(teamRepository, never()).save(any());
            verifyNoInteractions(eventPublisher);
        }

        @Test
        void unauthorizedCaller_failsBeforeCrossLeagueProbe() {
            Season target = season(SEASON_ID, LEAGUE_ID);
            when(seasonRepository.findById(SEASON_ID)).thenReturn(Optional.of(target));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID)));
            doThrow(new AccessDeniedException("nope"))
                    .when(permissionContext)
                    .assertAllowed(any(), any(), eq(PlaygroundResourceAction.CREATE));

            CopyTeamsRequest request = new CopyTeamsRequest(SOURCE_SEASON_ID, SEASON_ID, null, false, false);

            assertThatThrownBy(() -> service.copyTeamsFromPreviousSeason(request, principal()))
                    .isInstanceOf(InsufficientLeagueRoleException.class);

            verify(seasonRepository, never()).findById(SOURCE_SEASON_ID);
            verify(teamRepository, never()).save(any());
        }

        @Test
        void filtersByTeamIds_whenRequestSpecifiesSubset() {
            Season source = season(SOURCE_SEASON_ID, LEAGUE_ID);
            Season target = season(SEASON_ID, LEAGUE_ID);
            when(seasonRepository.findById(SEASON_ID)).thenReturn(Optional.of(target));
            when(seasonRepository.findById(SOURCE_SEASON_ID)).thenReturn(Optional.of(source));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID)));

            LeagueTeam src1 = team(TEAM_ID, SOURCE_SEASON_ID);
            LeagueTeam src2 = team(TEAM_ID + 1, SOURCE_SEASON_ID);
            when(teamRepository.findBySeasonIdAndArchivedAtIsNull(SOURCE_SEASON_ID))
                    .thenReturn(List.of(src1, src2));
            when(rosterRepository.findByTeamIdAndRemovedAtIsNull(anyLong())).thenReturn(List.of());

            CopyTeamsRequest request = new CopyTeamsRequest(SOURCE_SEASON_ID, SEASON_ID, List.of(TEAM_ID), false, true);

            CopyTeamsResult result = service.copyTeamsFromPreviousSeason(request, principal());

            List<CopyTeamsResult.Preview> previews = ((CopyTeamsResult.Planned) result).previews();
            assertThat(previews).hasSize(1);
            assertThat(previews.getFirst().sourceTeamId()).isEqualTo(TEAM_ID);
        }
    }

    /**
     * Team writes on an archived league: the role answer comes first, then the archived answer, before any state
     * check, no-op or write (D4). The decision is the share-locked row's, so the league entity here stays ACTIVE.
     */
    @Nested
    class ArchivedLeague {

        @Test
        void createTeam_archived_admin_throwsLeagueArchived_nothingSaved() {
            stubSeasonAndLeague();
            stubArchivedLeague();

            assertThatThrownBy(() -> service.createTeam(createRequest(), principal()))
                    .isInstanceOfSatisfying(
                            LeagueArchivedException.class,
                            e -> assertThat(e.getLeagueId()).isEqualTo(LEAGUE_ID));

            InOrder order = inOrder(permissionContext, ownerArchiveGate);
            order.verify(permissionContext).assertAllowed(any(), any(), eq(PlaygroundResourceAction.CREATE));
            order.verify(ownerArchiveGate).requireNotArchived(OwnerType.LEAGUE, LEAGUE_ID);
            verify(teamRepository, never()).save(any());
            verifyNoInteractions(eventPublisher);
        }

        @Test
        void createTeam_archived_nonAdmin_throwsInsufficientRole_gateNeverCalled() {
            stubSeasonAndLeague();
            stubArchivedLeague();
            denyRole();

            assertThatThrownBy(() -> service.createTeam(createRequest(), principal()))
                    .isInstanceOf(InsufficientLeagueRoleException.class);

            verify(ownerArchiveGate, never()).requireNotArchived(any(), any());
            verify(teamRepository, never()).save(any());
        }

        /** Archived precedes the version check, which would otherwise answer StaleWrite. */
        @Test
        void updateTeam_archived_staleVersion_throwsLeagueArchived_notStale() {
            LeagueTeam existing = stubTeam();
            existing.setVersion(3L);
            stubArchivedLeague();

            assertThatThrownBy(() -> service.updateTeam(renameRequest(2L), principal()))
                    .isInstanceOfSatisfying(
                            LeagueArchivedException.class,
                            e -> assertThat(e.getLeagueId()).isEqualTo(LEAGUE_ID));

            InOrder order = inOrder(permissionContext, ownerArchiveGate);
            order.verify(permissionContext).assertAllowed(any(), any(), eq(PlaygroundResourceAction.UPDATE));
            order.verify(ownerArchiveGate).requireNotArchived(OwnerType.LEAGUE, LEAGUE_ID);
            assertThat(existing.getName()).isEqualTo("Team " + TEAM_ID);
            verify(teamRepository, never()).save(any());
        }

        @Test
        void updateTeam_archived_nonAdmin_throwsInsufficientRole_gateNeverCalled() {
            stubTeam();
            stubArchivedLeague();
            denyRole();

            assertThatThrownBy(() -> service.updateTeam(renameRequest(null), principal()))
                    .isInstanceOf(InsufficientLeagueRoleException.class);

            verify(ownerArchiveGate, never()).requireNotArchived(any(), any());
            verify(teamRepository, never()).save(any());
        }

        /** Archived precedes the roster check and the same-captain no-op, which would return the team unchanged. */
        @Test
        void setCaptain_archived_sameCaptain_throwsLeagueArchived_notNoOp() {
            stubTeam().setCaptainUserId(CAPTAIN_USER_ID);
            when(rosterRepository.existsActiveRosterByTeamIdAndUserId(TEAM_ID, CAPTAIN_USER_ID))
                    .thenReturn(true);
            stubArchivedLeague();

            assertThatThrownBy(() -> service.setCaptain(TEAM_ID, CAPTAIN_USER_ID, principal()))
                    .isInstanceOfSatisfying(
                            LeagueArchivedException.class,
                            e -> assertThat(e.getLeagueId()).isEqualTo(LEAGUE_ID));

            InOrder order = inOrder(permissionContext, ownerArchiveGate);
            order.verify(permissionContext).assertAllowed(any(), any(), eq(PlaygroundResourceAction.UPDATE));
            order.verify(ownerArchiveGate).requireNotArchived(OwnerType.LEAGUE, LEAGUE_ID);
            verifyNoInteractions(rosterRepository);
            verify(teamRepository, never()).save(any());
            verifyNoInteractions(eventPublisher);
        }

        @Test
        void setCaptain_archived_nonAdmin_throwsInsufficientRole_gateNeverCalled() {
            stubTeam();
            stubArchivedLeague();
            denyRole();

            assertThatThrownBy(() -> service.setCaptain(TEAM_ID, null, principal()))
                    .isInstanceOf(InsufficientLeagueRoleException.class);

            verify(ownerArchiveGate, never()).requireNotArchived(any(), any());
            verify(teamRepository, never()).save(any());
        }

        /** Archived precedes the reference count and the already-archived team's idempotent repeat. */
        @Test
        void deleteTeam_archived_alreadyArchivedTeam_throwsLeagueArchived() {
            stubTeam().setArchivedAt(Instant.parse("2026-01-01T00:00:00Z"));
            when(teamInstanceRepository.countBySourceTeamId(TEAM_ID)).thenReturn(3L);
            stubArchivedLeague();

            assertThatThrownBy(() -> service.deleteTeam(TEAM_ID, principal()))
                    .isInstanceOfSatisfying(
                            LeagueArchivedException.class,
                            e -> assertThat(e.getLeagueId()).isEqualTo(LEAGUE_ID));

            InOrder order = inOrder(permissionContext, ownerArchiveGate);
            order.verify(permissionContext).assertAllowed(any(), any(), eq(PlaygroundResourceAction.DELETE));
            order.verify(ownerArchiveGate).requireNotArchived(OwnerType.LEAGUE, LEAGUE_ID);
            verify(teamInstanceRepository, never()).countBySourceTeamId(any());
            verify(teamRepository, never()).delete(any(LeagueTeam.class));
            verify(teamRepository, never()).save(any());
        }

        @Test
        void deleteTeam_archived_nonAdmin_throwsInsufficientRole_gateNeverCalled() {
            stubTeam();
            stubArchivedLeague();
            denyRole();

            assertThatThrownBy(() -> service.deleteTeam(TEAM_ID, principal()))
                    .isInstanceOf(InsufficientLeagueRoleException.class);

            verify(ownerArchiveGate, never()).requireNotArchived(any(), any());
            verify(teamRepository, never()).delete(any(LeagueTeam.class));
        }

        /** A dry run previews a copy that can no longer be applied, so it is refused too (D1). */
        @Test
        void copyTeams_archived_dryRun_throwsLeagueArchived() {
            stubSeasonAndLeague();
            when(seasonRepository.findById(SOURCE_SEASON_ID))
                    .thenReturn(Optional.of(season(SOURCE_SEASON_ID, LEAGUE_ID)));
            stubArchivedLeague();

            assertThatThrownBy(() -> service.copyTeamsFromPreviousSeason(copyRequest(true), principal()))
                    .isInstanceOfSatisfying(
                            LeagueArchivedException.class,
                            e -> assertThat(e.getLeagueId()).isEqualTo(LEAGUE_ID));

            InOrder order = inOrder(permissionContext, ownerArchiveGate);
            order.verify(permissionContext).assertAllowed(any(), any(), eq(PlaygroundResourceAction.CREATE));
            order.verify(ownerArchiveGate).requireNotArchived(OwnerType.LEAGUE, LEAGUE_ID);
            verify(seasonRepository, never()).findById(SOURCE_SEASON_ID);
            verifyNoInteractions(teamRepository, rosterRepository, eventPublisher);
        }

        @Test
        void copyTeams_archived_nonAdmin_throwsInsufficientRole_gateNeverCalled() {
            stubSeasonAndLeague();
            stubArchivedLeague();
            denyRole();

            assertThatThrownBy(() -> service.copyTeamsFromPreviousSeason(copyRequest(false), principal()))
                    .isInstanceOf(InsufficientLeagueRoleException.class);

            verify(ownerArchiveGate, never()).requireNotArchived(any(), any());
            verify(teamRepository, never()).save(any());
        }

        /** Season {@code SEASON_ID} in league {@code LEAGUE_ID}. */
        private void stubSeasonAndLeague() {
            when(seasonRepository.findById(SEASON_ID)).thenReturn(Optional.of(season(SEASON_ID, LEAGUE_ID)));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID)));
        }

        /** Team {@code TEAM_ID} of season {@code SEASON_ID} in league {@code LEAGUE_ID}. */
        private LeagueTeam stubTeam() {
            LeagueTeam existing = team(TEAM_ID, SEASON_ID);
            when(teamRepository.findById(TEAM_ID)).thenReturn(Optional.of(existing));
            stubSeasonAndLeague();
            return existing;
        }

        private void stubArchivedLeague() {
            doThrow(new LeagueArchivedException(LEAGUE_ID))
                    .when(ownerArchiveGate)
                    .requireNotArchived(OwnerType.LEAGUE, LEAGUE_ID);
        }

        private void denyRole() {
            doThrow(new AccessDeniedException("nope")).when(permissionContext).assertAllowed(any(), any(), any());
        }

        private static CreateLeagueTeamRequest createRequest() {
            return new CreateLeagueTeamRequest(SEASON_ID, "Reds", "red");
        }

        private static UpdateLeagueTeamRequest renameRequest(Long expectedVersion) {
            return new UpdateLeagueTeamRequest(TEAM_ID, "Renamed", null, expectedVersion);
        }

        private static CopyTeamsRequest copyRequest(boolean dryRun) {
            return new CopyTeamsRequest(SOURCE_SEASON_ID, SEASON_ID, null, true, dryRun);
        }
    }
}
