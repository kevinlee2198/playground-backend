package com.wilton.playground.league.competition.service.impl;

import static com.wilton.playground.common.test.EventMatchers.sameEventAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.GameCommands;
import com.wilton.playground.core.service.GameParentLocks;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.core.service.dto.GamesOfFilter;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.domain.SeasonStatus;
import com.wilton.playground.league.competition.event.SeasonStatusChangedEvent;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.SeasonGameRepository;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.competition.service.dto.CreateSeasonRequest;
import com.wilton.playground.league.competition.service.dto.UpdateSeasonRequest;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.exception.InvalidDateRangeException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.LeagueNotFoundException;
import com.wilton.playground.league.exception.SeasonEndDatePassedException;
import com.wilton.playground.league.exception.SeasonNotFoundException;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class SeasonServiceImplTest {

    private static final Long USER_ID = 7L;
    private static final Long ORG_ID = 42L;
    private static final Long LEAGUE_ID = 100L;
    private static final Long SEASON_ID = 10L;

    @Mock
    private SeasonRepository seasonRepository;

    @Mock
    private LeagueRepository leagueRepository;

    @Mock
    private SeasonGameRepository seasonGameRepository;

    @Mock
    private GameWriteGate gameWriteGate;

    @Mock
    private GameCommands gameCommands;

    @Mock
    private GameService gameService;

    @Mock
    private LeaguePermissionContext permissionContext;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private OwnerArchiveGate ownerArchiveGate;

    @Mock
    private EntityManager entityManager;

    private static final Instant NOW = Instant.parse("2026-12-01T07:30:00Z");

    private static final LocalDate NOV_29 = LocalDate.of(2026, 11, 29);
    private static final LocalDate NOV_30 = LocalDate.of(2026, 11, 30);

    private SeasonServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new SeasonServiceImpl(
                seasonRepository,
                leagueRepository,
                seasonGameRepository,
                mock(),
                gameWriteGate,
                gameCommands,
                gameService,
                permissionContext,
                eventPublisher,
                ownerArchiveGate,
                entityManager,
                Clock.fixed(NOW, ZoneOffset.UTC));
        when(seasonRepository.save(any(Season.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Nested
    class DeleteSeason {

        @Test
        void locksTheLeagueThenTheSeasonBeforeLoadingIt_thenItsGames_beforeItAsksWhetherOneWasPlayed_deletesItLast() {
            Season season = season(SEASON_ID, LEAGUE_ID, SeasonStatus.ACTIVE, NOV_30);
            stubLeague(LEAGUE_ID, "UTC");
            stubLockableSeason(season);
            List<LockedGame> games = List.of(GameParentLocks.locked(game(1L)), GameParentLocks.locked(game(2L)));
            when(seasonGameRepository.findGameIdsOfSeason(SEASON_ID)).thenReturn(List.of(1L, 2L));
            when(gameWriteGate.lockForWrite(List.of(1L, 2L))).thenReturn(games);

            service.deleteSeason(SEASON_ID, principal());

            InOrder order = inOrder(
                    ownerArchiveGate,
                    seasonRepository,
                    permissionContext,
                    gameWriteGate,
                    seasonGameRepository,
                    gameCommands);
            order.verify(seasonRepository).findLeagueIdById(SEASON_ID);
            order.verify(ownerArchiveGate).lockArchived(LEAGUE_ID);
            order.verify(seasonRepository).lockAgainstNewGames(SEASON_ID);
            order.verify(seasonRepository).findById(SEASON_ID);
            order.verify(permissionContext).assertAllowed(any(), any(), eq(PlaygroundResourceAction.DELETE));
            order.verify(gameWriteGate).lockForWrite(List.of(1L, 2L));
            order.verify(seasonGameRepository).findSeasonIdsWithAPlayedGame(Set.of(SEASON_ID));
            order.verify(gameCommands).deleteGames(games);
            order.verify(seasonRepository).delete(season);
        }

        @Test
        void unknownSeason_throwsSeasonNotFound_andLocksNothing() {
            when(seasonRepository.findLeagueIdById(SEASON_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.deleteSeason(SEASON_ID, principal()))
                    .isInstanceOf(SeasonNotFoundException.class);

            verifyNoInteractions(ownerArchiveGate);
            verify(seasonRepository, never()).delete(any());
        }

        @Test
        void seasonGoneOnceLocked_throwsSeasonNotFound() {
            when(seasonRepository.findLeagueIdById(SEASON_ID)).thenReturn(Optional.of(LEAGUE_ID));
            when(seasonRepository.lockAgainstNewGames(SEASON_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.deleteSeason(SEASON_ID, principal()))
                    .isInstanceOf(SeasonNotFoundException.class);

            verify(seasonRepository, never()).delete(any());
        }
    }

    @Nested
    class SetSeasonStatus {

        @Test
        void reopenAfterEndDatePassedInLeagueTimezone_throwsWithoutSaving() {
            stubLeague(LEAGUE_ID, "America/Los_Angeles");
            stubSeason(season(SEASON_ID, LEAGUE_ID, SeasonStatus.COMPLETED, NOV_29));

            assertThatThrownBy(() -> service.setSeasonStatus(SEASON_ID, SeasonStatus.ACTIVE, principal()))
                    .isInstanceOf(SeasonEndDatePassedException.class);
            verify(seasonRepository, never()).save(any());
            verifyNoInteractions(eventPublisher);
        }

        @Test
        void reopenOnTheEndDateItself_isAllowed() {
            stubLeague(LEAGUE_ID, "America/Los_Angeles");
            stubSeason(season(SEASON_ID, LEAGUE_ID, SeasonStatus.COMPLETED, NOV_30));

            Season result = service.setSeasonStatus(SEASON_ID, SeasonStatus.ACTIVE, principal());

            assertThat(result.getStatus()).isEqualTo(SeasonStatus.ACTIVE);
        }

        @Test
        void reopenWithoutEndDate_isAllowed() {
            stubLeague(LEAGUE_ID, "UTC");
            stubSeason(season(SEASON_ID, LEAGUE_ID, SeasonStatus.COMPLETED, null));

            assertThat(service.setSeasonStatus(SEASON_ID, SeasonStatus.ACTIVE, principal())
                            .getStatus())
                    .isEqualTo(SeasonStatus.ACTIVE);
        }

        @Test
        void completingAPastSeason_isAllowedAndRecordsTheActor() {
            stubLeague(LEAGUE_ID, "UTC");
            stubSeason(season(SEASON_ID, LEAGUE_ID, SeasonStatus.ACTIVE, NOV_29));

            service.setSeasonStatus(SEASON_ID, SeasonStatus.COMPLETED, principal());

            verify(eventPublisher)
                    .publishEvent(sameEventAs(new SeasonStatusChangedEvent(
                            SEASON_ID, LEAGUE_ID, SeasonStatus.ACTIVE, SeasonStatus.COMPLETED, USER_ID)));
        }

        @Test
        void sameStatus_isANoOpEvenPastEndDate() {
            stubLeague(LEAGUE_ID, "UTC");
            Season active = season(SEASON_ID, LEAGUE_ID, SeasonStatus.ACTIVE, NOV_29);
            stubSeason(active);

            assertThat(service.setSeasonStatus(SEASON_ID, SeasonStatus.ACTIVE, principal()))
                    .isSameAs(active);
            verify(seasonRepository, never()).save(any());
        }
    }

    @Nested
    class FindSeasonIdsDueForCompletion {

        @Test
        void comparesEndDateWithEachLeaguesLocalDate() {
            stubLeagues(league(100L, "America/Los_Angeles"), league(101L, "Pacific/Kiritimati"));
            when(seasonRepository.findByStatusAndEndDateBefore(SeasonStatus.ACTIVE, LocalDate.of(2026, 12, 2)))
                    .thenReturn(List.of(
                            season(1L, 100L, SeasonStatus.ACTIVE, NOV_30),
                            season(2L, 101L, SeasonStatus.ACTIVE, NOV_30),
                            season(3L, 100L, SeasonStatus.ACTIVE, NOV_29)));

            assertThat(service.findSeasonIdsDueForCompletion(NOW)).containsExactlyInAnyOrder(2L, 3L);
        }

        @Test
        void leagueWithInvalidTimezone_isSkippedWithoutBlockingOthers() {
            stubLeagues(league(100L, "Not/A_Zone"), league(101L, "UTC"));
            when(seasonRepository.findByStatusAndEndDateBefore(any(), any()))
                    .thenReturn(List.of(
                            season(1L, 100L, SeasonStatus.ACTIVE, NOV_29),
                            season(2L, 101L, SeasonStatus.ACTIVE, NOV_29)));

            assertThat(service.findSeasonIdsDueForCompletion(NOW)).containsExactly(2L);
        }

        @Test
        void noCandidates_skipsTheLeagueLookup() {
            when(seasonRepository.findByStatusAndEndDateBefore(any(), any())).thenReturn(List.of());

            assertThat(service.findSeasonIdsDueForCompletion(NOW)).isEmpty();
            verifyNoInteractions(leagueRepository);
        }

        @Test
        void skipsSeasonsOfArchivedLeagues() {
            stubLeagues(archivedLeague(100L), league(101L, "UTC"));
            when(seasonRepository.findByStatusAndEndDateBefore(any(), any()))
                    .thenReturn(List.of(
                            season(1L, 100L, SeasonStatus.ACTIVE, NOV_29),
                            season(2L, 101L, SeasonStatus.ACTIVE, NOV_29)));

            assertThat(service.findSeasonIdsDueForCompletion(NOW)).containsExactly(2L);
            verifyNoInteractions(ownerArchiveGate);
        }
    }

    @Nested
    class AutoCompleteSeason {

        @Test
        void dueActiveSeason_completesAndPublishesWithoutActor() {
            stubLeague(LEAGUE_ID, "UTC");
            stubSeason(season(SEASON_ID, LEAGUE_ID, SeasonStatus.ACTIVE, NOV_30));

            assertThat(service.autoCompleteSeason(SEASON_ID, NOW)).isTrue();

            ArgumentCaptor<Season> saved = ArgumentCaptor.forClass(Season.class);
            verify(seasonRepository).save(saved.capture());
            assertThat(saved.getValue().getStatus()).isEqualTo(SeasonStatus.COMPLETED);
            verify(eventPublisher)
                    .publishEvent(sameEventAs(new SeasonStatusChangedEvent(
                            SEASON_ID, LEAGUE_ID, SeasonStatus.ACTIVE, SeasonStatus.COMPLETED, null)));
        }

        @Test
        void endDateExtendedSinceTheCandidateScan_isANoOp() {
            stubLeague(LEAGUE_ID, "America/Los_Angeles");
            stubSeason(season(SEASON_ID, LEAGUE_ID, SeasonStatus.ACTIVE, NOV_30));

            assertThat(service.autoCompleteSeason(SEASON_ID, NOW)).isFalse();
            verify(seasonRepository, never()).save(any());
            verifyNoInteractions(eventPublisher);
        }

        @Test
        void alreadyCompleted_isANoOp() {
            stubLeague(LEAGUE_ID, "UTC");
            stubSeason(season(SEASON_ID, LEAGUE_ID, SeasonStatus.COMPLETED, NOV_29));

            assertThat(service.autoCompleteSeason(SEASON_ID, NOW)).isFalse();
            verifyNoInteractions(eventPublisher);
        }

        @Test
        void deletedSeason_isANoOp() {
            when(seasonRepository.findLeagueIdById(SEASON_ID)).thenReturn(Optional.empty());

            assertThat(service.autoCompleteSeason(SEASON_ID, NOW)).isFalse();
        }

        @Test
        void aSeasonDeletedWhileItWaitedForTheLock_isANoOp() {
            when(seasonRepository.findLeagueIdById(SEASON_ID)).thenReturn(Optional.of(LEAGUE_ID));
            when(seasonRepository.findWithLockById(SEASON_ID)).thenReturn(Optional.empty());

            assertThat(service.autoCompleteSeason(SEASON_ID, NOW)).isFalse();
            verifyNoInteractions(eventPublisher);
        }

        @Test
        void archivedLeague_returnsFalse_noSaveNoEvent() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(archivedLeague(LEAGUE_ID)));
            stubSeason(season(SEASON_ID, LEAGUE_ID, SeasonStatus.ACTIVE, NOV_29));
            when(ownerArchiveGate.lockArchived(LEAGUE_ID)).thenReturn(true);

            assertThat(service.autoCompleteSeason(SEASON_ID, NOW)).isFalse();
            verify(seasonRepository, never()).save(any());
            verifyNoInteractions(eventPublisher);
        }

        @Test
        void decidesUnderTheLock_activeEntityButArchivedRow_returnsFalse() {
            stubLeague(LEAGUE_ID, "UTC");
            stubSeason(season(SEASON_ID, LEAGUE_ID, SeasonStatus.ACTIVE, NOV_29));
            when(ownerArchiveGate.lockArchived(LEAGUE_ID)).thenReturn(true);

            assertThat(service.autoCompleteSeason(SEASON_ID, NOW)).isFalse();
            verify(seasonRepository, never()).save(any());
            verifyNoInteractions(eventPublisher);
        }
    }

    @Nested
    class ArchivedLeague {

        @Test
        void createSeason_archived_admin_throwsLeagueArchived_nothingSaved() {
            stubLeague(LEAGUE_ID, "UTC");
            stubArchivedLeague();

            assertThatThrownBy(() -> service.createSeason(createRequest(NOV_29, NOV_30), principal()))
                    .isInstanceOfSatisfying(
                            LeagueArchivedException.class,
                            e -> assertThat(e.getLeagueId()).isEqualTo(LEAGUE_ID));

            InOrder order = inOrder(permissionContext, ownerArchiveGate);
            order.verify(permissionContext).assertAllowed(any(), any(), eq(PlaygroundResourceAction.CREATE));
            order.verify(ownerArchiveGate).requireNotArchived(OwnerType.LEAGUE, LEAGUE_ID);
            verify(seasonRepository, never()).saveAndFlush(any());
            verifyNoInteractions(eventPublisher);
        }

        @Test
        void createSeason_archived_nonAdmin_throwsInsufficientRole_gateNeverCalled() {
            stubLeague(LEAGUE_ID, "UTC");
            stubArchivedLeague();
            denyRole();

            assertThatThrownBy(() -> service.createSeason(createRequest(NOV_29, NOV_30), principal()))
                    .isInstanceOf(InsufficientLeagueRoleException.class);

            verify(ownerArchiveGate, never()).requireNotArchived(any(), any());
            verify(seasonRepository, never()).saveAndFlush(any());
        }

        @Test
        void createSeason_archived_invalidDates_throwsInvalidDateRange() {
            stubLeague(LEAGUE_ID, "UTC");
            stubArchivedLeague();

            assertThatThrownBy(() -> service.createSeason(createRequest(NOV_30, NOV_29), principal()))
                    .isInstanceOf(InvalidDateRangeException.class);

            verify(ownerArchiveGate, never()).requireNotArchived(any(), any());
            verify(seasonRepository, never()).saveAndFlush(any());
        }

        @Test
        void updateSeason_archived_admin_throwsLeagueArchived_nothingChanged() {
            stubLeague(LEAGUE_ID, "UTC");
            Season season = season(SEASON_ID, LEAGUE_ID, SeasonStatus.ACTIVE, NOV_30);
            stubSeason(season);
            stubArchivedLeague();

            assertThatThrownBy(() -> service.updateSeason(renameRequest(), principal()))
                    .isInstanceOfSatisfying(
                            LeagueArchivedException.class,
                            e -> assertThat(e.getLeagueId()).isEqualTo(LEAGUE_ID));

            verify(permissionContext).assertAllowed(any(), any(), eq(PlaygroundResourceAction.UPDATE));
            assertThat(season.getName()).isEqualTo("Season " + SEASON_ID);
            verify(seasonRepository, never()).save(any());
        }

        @Test
        void updateSeason_archived_nonAdmin_throwsInsufficientRole_notLeagueArchived() {
            stubLeague(LEAGUE_ID, "UTC");
            stubSeason(season(SEASON_ID, LEAGUE_ID, SeasonStatus.ACTIVE, NOV_30));
            stubArchivedLeague();
            denyRole();

            assertThatThrownBy(() -> service.updateSeason(renameRequest(), principal()))
                    .isInstanceOf(InsufficientLeagueRoleException.class);

            verify(seasonRepository, never()).save(any());
        }

        @Test
        void setSeasonStatus_archived_sameStatus_throwsLeagueArchived_notNoOp() {
            stubLeague(LEAGUE_ID, "UTC");
            stubSeason(season(SEASON_ID, LEAGUE_ID, SeasonStatus.ACTIVE, NOV_30));
            stubArchivedLeague();

            assertThatThrownBy(() -> service.setSeasonStatus(SEASON_ID, SeasonStatus.ACTIVE, principal()))
                    .isInstanceOfSatisfying(
                            LeagueArchivedException.class,
                            e -> assertThat(e.getLeagueId()).isEqualTo(LEAGUE_ID));

            verify(permissionContext).assertAllowed(any(), any(), eq(PlaygroundResourceAction.SET_STATUS));
            verify(seasonRepository, never()).save(any());
            verifyNoInteractions(eventPublisher);
        }

        @Test
        void setSeasonStatus_archived_nonAdmin_throwsInsufficientRole_notLeagueArchived() {
            stubLeague(LEAGUE_ID, "UTC");
            stubSeason(season(SEASON_ID, LEAGUE_ID, SeasonStatus.ACTIVE, NOV_30));
            stubArchivedLeague();
            denyRole();

            assertThatThrownBy(() -> service.setSeasonStatus(SEASON_ID, SeasonStatus.COMPLETED, principal()))
                    .isInstanceOf(InsufficientLeagueRoleException.class);

            verify(seasonRepository, never()).save(any());
        }

        @Test
        void deleteSeason_archived_admin_throwsLeagueArchived_nothingDeleted() {
            stubLeague(LEAGUE_ID, "UTC");
            stubLockableSeason(season(SEASON_ID, LEAGUE_ID, SeasonStatus.ACTIVE, NOV_30));
            when(ownerArchiveGate.lockArchived(LEAGUE_ID)).thenReturn(true);

            assertThatThrownBy(() -> service.deleteSeason(SEASON_ID, principal()))
                    .isInstanceOfSatisfying(
                            LeagueArchivedException.class,
                            e -> assertThat(e.getLeagueId()).isEqualTo(LEAGUE_ID));

            verify(permissionContext).assertAllowed(any(), any(), eq(PlaygroundResourceAction.DELETE));
            verify(seasonRepository, never()).delete(any());
        }

        @Test
        void deleteSeason_archived_nonAdmin_throwsInsufficientRole_notLeagueArchived() {
            stubLeague(LEAGUE_ID, "UTC");
            stubLockableSeason(season(SEASON_ID, LEAGUE_ID, SeasonStatus.ACTIVE, NOV_30));
            when(ownerArchiveGate.lockArchived(LEAGUE_ID)).thenReturn(true);
            denyRole();

            assertThatThrownBy(() -> service.deleteSeason(SEASON_ID, principal()))
                    .isInstanceOf(InsufficientLeagueRoleException.class);

            verify(seasonRepository, never()).delete(any());
        }

        private void stubArchivedLeague() {
            doThrow(new LeagueArchivedException(LEAGUE_ID))
                    .when(ownerArchiveGate)
                    .requireNotArchived(OwnerType.LEAGUE, LEAGUE_ID);
            when(ownerArchiveGate.lockArchived(LEAGUE_ID)).thenReturn(true);
        }

        private void denyRole() {
            doThrow(new AccessDeniedException("nope")).when(permissionContext).assertAllowed(any(), any(), any());
        }

        private static CreateSeasonRequest createRequest(LocalDate startDate, LocalDate endDate) {
            return new CreateSeasonRequest(UUID.randomUUID(), LEAGUE_ID, "Spring", startDate, endDate);
        }

        private static UpdateSeasonRequest renameRequest() {
            return new UpdateSeasonRequest(SEASON_ID, "Renamed", null, null);
        }
    }

    private void stubSeason(Season season) {
        when(seasonRepository.findLeagueIdById(season.getId())).thenReturn(Optional.of(season.getLeagueId()));
        when(seasonRepository.findWithLockById(season.getId())).thenReturn(Optional.of(season));
    }

    private void stubLockableSeason(Season season) {
        when(seasonRepository.findLeagueIdById(season.getId())).thenReturn(Optional.of(season.getLeagueId()));
        when(seasonRepository.findById(season.getId())).thenReturn(Optional.of(season));
        when(seasonRepository.lockAgainstNewGames(season.getId())).thenReturn(Optional.of(season.getId()));
    }

    private void stubLeague(Long leagueId, String timezone) {
        when(leagueRepository.findById(leagueId)).thenReturn(Optional.of(league(leagueId, timezone)));
    }

    private void stubLeagues(League... leagues) {
        when(leagueRepository.findAllById(any())).thenReturn(List.of(leagues));
    }

    private League league(Long id, String timezone) {
        League l = league(LeagueVisibility.PUBLIC);
        l.setId(id);
        l.setTimezone(timezone);
        return l;
    }

    private League archivedLeague(Long id) {
        League l = league(id, "UTC");
        l.setArchivedAt(NOW);
        return l;
    }

    private static Season season(Long id, Long leagueId, SeasonStatus status, LocalDate endDate) {
        Season s = new Season();
        s.setId(id);
        s.setLeagueId(leagueId);
        s.setName("Season " + id);
        s.setStatus(status);
        s.setEndDate(endDate);
        return s;
    }

    @Nested
    class FindCurrentByLeagues {

        private static final LocalDate SEP_1 = LocalDate.of(2026, 9, 1);
        private static final LocalDate OCT_1 = LocalDate.of(2026, 10, 1);
        private static final LocalDate DEC_1 = LocalDate.of(2026, 12, 1);
        private static final LocalDate DEC_31 = LocalDate.of(2026, 12, 31);
        private static final LocalDate JAN_15 = LocalDate.of(2027, 1, 15);
        private static final LocalDate MAR_1 = LocalDate.of(2027, 3, 1);

        @Test
        void aSeasonThatRunsToday_beforeAnEndedOne_andBeforeOneToCome() {
            assertThat(currentOf(season(1L, SEP_1, DEC_1), season(2L, OCT_1, NOV_30), season(3L, JAN_15, null)))
                    .isEqualTo(1L);
        }

        @Test
        void aSeasonWithoutDates_runsToday() {
            assertThat(currentOf(season(1L, null, null), season(2L, OCT_1, NOV_30), season(3L, JAN_15, null)))
                    .isEqualTo(1L);
        }

        @Test
        void ofSeveralThatRunToday_theOneThatStartedLast_andOneWithoutAStartComesAfterThem() {
            assertThat(currentOf(season(1L, OCT_1, DEC_31), season(2L, SEP_1, null), season(3L, null, null)))
                    .isEqualTo(1L);
        }

        @Test
        void noneRunsToday_theOneThatStartedLast_beforeOneToCome() {
            assertThat(currentOf(season(1L, OCT_1, NOV_29), season(2L, SEP_1, NOV_30), season(3L, JAN_15, null)))
                    .isEqualTo(1L);
        }

        @Test
        void noneHasStarted_theNextToStart() {
            assertThat(currentOf(season(1L, JAN_15, null), season(2L, MAR_1, null)))
                    .isEqualTo(1L);
        }

        @Test
        void equalDates_theOneMadeLast_thenTheHighestId() {
            Season madeLast = season(1L, SEP_1, null);
            madeLast.setCreatedDate(NOW);
            Season madeBefore = season(2L, SEP_1, null);
            madeBefore.setCreatedDate(NOW.minusSeconds(1));
            Season madeAtTheSameTime = season(3L, SEP_1, null);
            madeAtTheSameTime.setCreatedDate(NOW);

            assertThat(currentOf(madeLast, madeBefore)).isEqualTo(1L);
            assertThat(currentOf(madeLast, madeAtTheSameTime)).isEqualTo(3L);
        }

        @Test
        void todayIsTheLeaguesOwn() {
            Season ending = season(1L, SEP_1, NOV_30);
            Season starting = season(2L, DEC_1, null);

            assertThat(currentIn("UTC", ending, starting)).isEqualTo(2L);
            assertThat(currentIn("America/Los_Angeles", ending, starting)).isEqualTo(1L);
        }

        private Long currentOf(Season... seasons) {
            return currentIn("UTC", seasons);
        }

        private Long currentIn(String timezone, Season... seasons) {
            stubLeagues(league(LEAGUE_ID, timezone));
            when(seasonRepository.findByLeagueIdInAndStatus(Set.of(LEAGUE_ID), SeasonStatus.ACTIVE))
                    .thenReturn(List.of(seasons));
            return service.findCurrentByLeagues(Set.of(LEAGUE_ID))
                    .get(LEAGUE_ID)
                    .getId();
        }

        private static Season season(Long id, LocalDate startDate, LocalDate endDate) {
            Season s = SeasonServiceImplTest.season(id, LEAGUE_ID, SeasonStatus.ACTIVE, endDate);
            s.setStartDate(startDate);
            return s;
        }
    }

    @Nested
    class FindGamesForSeason {

        @Test
        void readDenied_returnsEmptyWindowAndAsksForNoGames() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LeagueVisibility.UNLISTED)));
            when(permissionContext.isAllowed(any(), any(), eq(PlaygroundResourceAction.READ)))
                    .thenReturn(false);

            Window<Game> result =
                    service.findGamesForSeason(SEASON_ID, LEAGUE_ID, GamesOfFilter.NONE, scrollable(), principal());

            assertThat(result.isEmpty()).isTrue();
            verifyNoInteractions(gameService);
        }

        @Test
        void leagueNotFound_throws() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.findGamesForSeason(
                            SEASON_ID, LEAGUE_ID, GamesOfFilter.NONE, scrollable(), principal()))
                    .isInstanceOf(LeagueNotFoundException.class);
            verifyNoInteractions(gameService);
        }
    }

    private static Scrollable scrollable() {
        return new Scrollable(ScrollPosition.keyset(), Limit.of(20), Sort.by("id"));
    }

    private League league(LeagueVisibility visibility) {
        League l = new League();
        l.setId(LEAGUE_ID);
        l.setOrganizationId(ORG_ID);
        l.setName("League " + LEAGUE_ID);
        l.setSportType(SportType.BASKETBALL);
        l.setVisibility(visibility);
        l.setTimezone("UTC");
        l.setCreatedByUserId(1L);
        return l;
    }

    private static Game game(Long id) {
        Game g = new Game();
        g.setId(id);
        g.setSeasonId(SEASON_ID);
        return g;
    }

    private static PlaygroundPrincipal principal() {
        return new PlaygroundPrincipal(
                USER_ID,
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
