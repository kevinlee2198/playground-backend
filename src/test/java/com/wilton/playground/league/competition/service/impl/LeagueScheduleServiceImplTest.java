package com.wilton.playground.league.competition.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.GameNotFoundException;
import com.wilton.playground.common.exception.InvalidGameStatusTransitionException;
import com.wilton.playground.common.exception.TeamInstanceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.league.competition.domain.GameResult;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueStatus;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.event.GameForfeitedEvent;
import com.wilton.playground.league.competition.event.GameRescheduledEvent;
import com.wilton.playground.league.competition.event.GameScheduledEvent;
import com.wilton.playground.league.competition.event.TeamInstanceRefreshedFromTemplateEvent;
import com.wilton.playground.league.competition.repository.GameResultRepository;
import com.wilton.playground.league.competition.repository.LeaguePlayerRepository;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRosterRepository;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.competition.service.LeagueScheduleService;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGameRequest;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGamesServiceResult;
import com.wilton.playground.league.exception.ArchivedLeagueTeamException;
import com.wilton.playground.league.exception.BatchCapExceededException;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.exception.InvalidScheduleInputException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.LeagueNotFoundException;
import com.wilton.playground.league.exception.LeagueTeamNotFoundException;
import com.wilton.playground.league.exception.SeasonNotFoundException;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import com.wilton.playground.league.shared.security.OwnerArchiveGate.GameLeagueLock;
import com.wilton.playground.league.shared.service.dto.GameDefaults;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import java.time.Instant;
import java.util.ArrayList;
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
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class LeagueScheduleServiceImplTest {

    private static final Long CREATOR_ID = 7L;
    private static final Long ORG_ID = 42L;
    private static final Long LEAGUE_ID = 100L;
    private static final Long OTHER_LEAGUE_ID = 200L;
    private static final Long SEASON_ID = 10L;
    private static final Long HOME_TEAM_ID = 50L;
    private static final Long AWAY_TEAM_ID = 51L;
    private static final Long GAME_ID = 300L;
    private static final Long HOME_TI_ID = 400L;
    private static final Long AWAY_TI_ID = 401L;
    private static final Instant START_DATE = Instant.parse("2026-06-01T18:00:00Z");
    private static final Instant NEW_START_DATE = Instant.parse("2026-06-08T18:00:00Z");

    @Mock
    private LeagueRepository leagueRepository;

    @Mock
    private SeasonRepository seasonRepository;

    @Mock
    private LeagueTeamRepository teamRepository;

    @Mock
    private LeagueTeamRosterRepository rosterRepository;

    @Mock
    private LeaguePlayerRepository playerRepository;

    @Mock
    private GameRepository gameRepository;

    @Mock
    private TeamInstanceRepository teamInstanceRepository;

    @Mock
    private GameResultRepository gameResultRepository;

    @Mock
    private GameService gameService;

    @Mock
    private GameParticipantService gameParticipantService;

    @Mock
    private PlaygroundUserRepository playgroundUserRepository;

    @Mock
    private LeaguePermissionContext permissionContext;

    @Mock
    private LeagueGameReadGate leagueGameReadGate;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private GameEventPublisher gameEventPublisher;

    @Mock
    private OwnerArchiveGate ownerArchiveGate;

    @Mock
    private LeagueScheduleService self;

    private LeagueScheduleServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new LeagueScheduleServiceImpl(
                leagueRepository,
                seasonRepository,
                teamRepository,
                rosterRepository,
                playerRepository,
                gameRepository,
                teamInstanceRepository,
                gameResultRepository,
                gameService,
                gameParticipantService,
                playgroundUserRepository,
                permissionContext,
                leagueGameReadGate,
                eventPublisher,
                gameEventPublisher,
                ownerArchiveGate,
                self);
        doNothing().when(permissionContext).assertAllowed(any(), any(), any());
        when(ownerArchiveGate.lockLeagueOfGame(any())).thenReturn(new GameLeagueLock(LEAGUE_ID, false));
        when(rosterRepository.findByTeamIdAndRemovedAtIsNull(any())).thenReturn(List.of());
        when(playerRepository.findByIdIn(any())).thenReturn(List.of());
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

    private League league(Long leagueId, LeagueStatus status) {
        League l = new League();
        l.setId(leagueId);
        l.setOrganizationId(ORG_ID);
        l.setSlug("league-" + leagueId);
        l.setName("League " + leagueId);
        l.setSportType(SportType.BASKETBALL);
        l.setVisibility(LeagueVisibility.PUBLIC);
        l.setStatus(status);
        l.setTimezone("America/New_York");
        l.setGameDefaults(new GameDefaults.Basketball(BasketballFormat.FIVE_ON_FIVE, 4));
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
        t.setColor("blue");
        return t;
    }

    private Game game(Long id, Long leagueId, Long seasonId, GameStatus status) {
        Game g = new Game();
        g.setId(id);
        g.setLeagueId(leagueId);
        g.setSeasonId(seasonId);
        g.setGameStatus(status);
        g.setSportType(SportType.BASKETBALL);
        g.setStartDate(START_DATE);
        g.setVisibility(GameVisibility.PUBLIC);
        return g;
    }

    private TeamInstance teamInstance(Long id, Long gameId) {
        TeamInstance ti = new TeamInstance();
        ti.setId(id);
        Game g = new Game();
        g.setId(gameId);
        ti.setGame(g);
        return ti;
    }

    private void stubArchivedLeagueOfGame() {
        when(ownerArchiveGate.lockLeagueOfGame(GAME_ID)).thenReturn(new GameLeagueLock(LEAGUE_ID, true));
    }

    private void stubArchivedLeague() {
        doThrow(new LeagueArchivedException(LEAGUE_ID))
                .when(ownerArchiveGate)
                .requireNotArchived(OwnerType.LEAGUE, LEAGUE_ID);
    }

    // -------------------------------------------------------------------------
    // createScheduledGame
    // -------------------------------------------------------------------------

    @Nested
    class CreateScheduledGame {

        private CreateScheduledGameRequest request(Long homeTeamId, Long awayTeamId) {
            return new CreateScheduledGameRequest(
                    LEAGUE_ID, SEASON_ID, homeTeamId, awayTeamId, START_DATE, null, null, GameVisibility.PUBLIC);
        }

        private void stubLeagueAndSeason() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));
            when(seasonRepository.findById(SEASON_ID)).thenReturn(Optional.of(season(SEASON_ID, LEAGUE_ID)));
        }

        private void stubTeams() {
            LeagueTeam home = team(HOME_TEAM_ID, SEASON_ID);
            LeagueTeam away = team(AWAY_TEAM_ID, SEASON_ID);
            when(teamRepository.findById(HOME_TEAM_ID)).thenReturn(Optional.of(home));
            when(teamRepository.findById(AWAY_TEAM_ID)).thenReturn(Optional.of(away));
            // season for league-membership check inside requireTeam
            when(seasonRepository.findById(SEASON_ID)).thenReturn(Optional.of(season(SEASON_ID, LEAGUE_ID)));
        }

        @Test
        void happyPath_returnsGameAndPublishesEvent() {
            stubLeagueAndSeason();
            stubTeams();
            Game created = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED);
            when(gameService.createGame(any(), any())).thenReturn(created);

            Game result = service.createScheduledGame(request(HOME_TEAM_ID, AWAY_TEAM_ID), principal());

            assertThat(result.getId()).isEqualTo(GAME_ID);
            verify(gameParticipantService, org.mockito.Mockito.times(2)).createTeamInstance(any(), any());

            ArgumentCaptor<GameScheduledEvent> captor = ArgumentCaptor.forClass(GameScheduledEvent.class);
            verify(eventPublisher).publishEvent(captor.capture());
            GameScheduledEvent event = captor.getValue();
            assertThat(event.gameId()).isEqualTo(GAME_ID);
            assertThat(event.leagueId()).isEqualTo(LEAGUE_ID);
            assertThat(event.seasonId()).isEqualTo(SEASON_ID);
            assertThat(event.scheduledById()).isEqualTo(CREATOR_ID);
        }

        @Test
        void pinnedSeason_reusedForBothTeams_noRedundantSeasonFetch() {
            stubLeagueAndSeason();
            stubTeams();
            when(gameService.createGame(any(), any()))
                    .thenReturn(game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED));

            service.createScheduledGame(request(HOME_TEAM_ID, AWAY_TEAM_ID), principal());

            // The request pins a season, so it is loaded and league-checked exactly once. requireTeam
            // reuses that already-validated season for both home and away rather than re-fetching it
            // per team (previously 3 findById calls: 1 for the request + 2 inside requireTeam).
            verify(seasonRepository, times(1)).findById(SEASON_ID);
        }

        @Test
        void unpinnedSeason_sharedByBothTeams_fetchedOnce() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));
            // Request pins no season, so requireTeam loads each team's own season to league-check it.
            // Home and away share a season, so the shared computeIfAbsent cache fetches the row once
            // (home loads it; away reuses the cached instance) instead of twice.
            when(teamRepository.findById(HOME_TEAM_ID)).thenReturn(Optional.of(team(HOME_TEAM_ID, SEASON_ID)));
            when(teamRepository.findById(AWAY_TEAM_ID)).thenReturn(Optional.of(team(AWAY_TEAM_ID, SEASON_ID)));
            when(seasonRepository.findById(SEASON_ID)).thenReturn(Optional.of(season(SEASON_ID, LEAGUE_ID)));
            when(gameService.createGame(any(), any()))
                    .thenReturn(game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED));

            CreateScheduledGameRequest noSeasonRequest = new CreateScheduledGameRequest(
                    LEAGUE_ID, null, HOME_TEAM_ID, AWAY_TEAM_ID, START_DATE, null, null, GameVisibility.PUBLIC);
            service.createScheduledGame(noSeasonRequest, principal());

            verify(seasonRepository, times(1)).findById(SEASON_ID);
        }

        @Test
        void homeAwaySame_throwsInvalidScheduleInput() {
            assertThatThrownBy(() -> service.createScheduledGame(request(HOME_TEAM_ID, HOME_TEAM_ID), principal()))
                    .isInstanceOf(InvalidScheduleInputException.class);

            verify(leagueRepository, never()).findById(any());
            verify(ownerArchiveGate, never()).requireNotArchived(any(), any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void leagueNotFound_throwsLeagueNotFound() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.createScheduledGame(request(HOME_TEAM_ID, AWAY_TEAM_ID), principal()))
                    .isInstanceOf(LeagueNotFoundException.class);
        }

        /** The decision is the share-locked row's: the entity read before the lock says ACTIVE. */
        @Test
        void leagueArchived_throwsLeagueArchived() {
            stubLeagueAndSeason();
            stubArchivedLeague();

            assertThatThrownBy(() -> service.createScheduledGame(request(HOME_TEAM_ID, AWAY_TEAM_ID), principal()))
                    .isInstanceOfSatisfying(
                            LeagueArchivedException.class,
                            e -> assertThat(e.getLeagueId()).isEqualTo(LEAGUE_ID));

            InOrder order = inOrder(permissionContext, ownerArchiveGate);
            order.verify(permissionContext).assertAllowed(any(), any(), any());
            order.verify(ownerArchiveGate).requireNotArchived(OwnerType.LEAGUE, LEAGUE_ID);
            verify(seasonRepository, never()).findById(any());
            verify(gameService, never()).createGame(any(), any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        /** An ARCHIVED entity read before the lock does not decide: the locked row (here ACTIVE) does. */
        @Test
        void archivedEntity_gatePasses_schedules() {
            stubTeams();
            when(leagueRepository.findById(LEAGUE_ID))
                    .thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ARCHIVED)));
            when(gameService.createGame(any(), any()))
                    .thenReturn(game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED));

            Game result = service.createScheduledGame(request(HOME_TEAM_ID, AWAY_TEAM_ID), principal());

            assertThat(result.getId()).isEqualTo(GAME_ID);
            InOrder order = inOrder(permissionContext, ownerArchiveGate, seasonRepository, gameService);
            order.verify(permissionContext).assertAllowed(any(), any(), any());
            order.verify(ownerArchiveGate).requireNotArchived(OwnerType.LEAGUE, LEAGUE_ID);
            order.verify(seasonRepository).findById(SEASON_ID);
            order.verify(gameService).createGame(any(), any());
        }

        @Test
        void createScheduledGame_archived_nonAdmin_throwsInsufficientRole_notArchived() {
            when(leagueRepository.findById(LEAGUE_ID))
                    .thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ARCHIVED)));
            stubArchivedLeague();
            doThrow(new AccessDeniedException("nope")).when(permissionContext).assertAllowed(any(), any(), any());

            assertThatThrownBy(() -> service.createScheduledGame(request(HOME_TEAM_ID, AWAY_TEAM_ID), principal()))
                    .isInstanceOf(InsufficientLeagueRoleException.class);

            verify(ownerArchiveGate, never()).requireNotArchived(any(), any());
        }

        @Test
        void cerbosDenial_propagates() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));
            doThrow(new AccessDeniedException("nope")).when(permissionContext).assertAllowed(any(), any(), any());

            assertThatThrownBy(() -> service.createScheduledGame(request(HOME_TEAM_ID, AWAY_TEAM_ID), principal()))
                    .isInstanceOf(InsufficientLeagueRoleException.class)
                    .satisfies(thrown -> assertThat(((InsufficientLeagueRoleException) thrown).getLeagueId())
                            .isEqualTo(LEAGUE_ID));

            verify(gameService, never()).createGame(any(), any());
        }

        @Test
        void seasonNotFound_throwsSeasonNotFound() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));
            when(seasonRepository.findById(SEASON_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.createScheduledGame(request(HOME_TEAM_ID, AWAY_TEAM_ID), principal()))
                    .isInstanceOf(SeasonNotFoundException.class);
        }

        @Test
        void seasonNotInLeague_throwsInvalidScheduleInput() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));
            when(seasonRepository.findById(SEASON_ID)).thenReturn(Optional.of(season(SEASON_ID, OTHER_LEAGUE_ID)));

            assertThatThrownBy(() -> service.createScheduledGame(request(HOME_TEAM_ID, AWAY_TEAM_ID), principal()))
                    .isInstanceOf(InvalidScheduleInputException.class);
        }

        @Test
        void teamNotFound_throwsLeagueTeamNotFound() {
            stubLeagueAndSeason();
            when(teamRepository.findById(HOME_TEAM_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.createScheduledGame(request(HOME_TEAM_ID, AWAY_TEAM_ID), principal()))
                    .isInstanceOf(LeagueTeamNotFoundException.class);
        }

        @Test
        void teamArchived_throwsArchivedLeagueTeam() {
            stubLeagueAndSeason();
            LeagueTeam archivedTeam = team(HOME_TEAM_ID, SEASON_ID);
            archivedTeam.setArchivedAt(Instant.parse("2026-01-01T00:00:00Z"));
            when(teamRepository.findById(HOME_TEAM_ID)).thenReturn(Optional.of(archivedTeam));

            assertThatThrownBy(() -> service.createScheduledGame(request(HOME_TEAM_ID, AWAY_TEAM_ID), principal()))
                    .isInstanceOf(ArchivedLeagueTeamException.class);
        }

        @Test
        void teamNotInSeason_throwsInvalidScheduleInput() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));
            // season resolves correctly
            when(seasonRepository.findById(SEASON_ID)).thenReturn(Optional.of(season(SEASON_ID, LEAGUE_ID)));
            // home team belongs to a different season
            Long otherSeasonId = 99L;
            LeagueTeam homeWrongSeason = team(HOME_TEAM_ID, otherSeasonId);
            when(teamRepository.findById(HOME_TEAM_ID)).thenReturn(Optional.of(homeWrongSeason));

            assertThatThrownBy(() -> service.createScheduledGame(request(HOME_TEAM_ID, AWAY_TEAM_ID), principal()))
                    .isInstanceOf(InvalidScheduleInputException.class);
        }

        @Test
        void teamNotInLeague_throwsInvalidScheduleInput() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));
            // request has no season — only league-level check applies
            CreateScheduledGameRequest noSeasonRequest = new CreateScheduledGameRequest(
                    LEAGUE_ID, null, HOME_TEAM_ID, AWAY_TEAM_ID, START_DATE, null, null, GameVisibility.PUBLIC);
            LeagueTeam homeTeam = team(HOME_TEAM_ID, SEASON_ID);
            when(teamRepository.findById(HOME_TEAM_ID)).thenReturn(Optional.of(homeTeam));
            // team's season belongs to a different league
            when(seasonRepository.findById(SEASON_ID)).thenReturn(Optional.of(season(SEASON_ID, OTHER_LEAGUE_ID)));

            assertThatThrownBy(() -> service.createScheduledGame(noSeasonRequest, principal()))
                    .isInstanceOf(InvalidScheduleInputException.class);
        }

        @Test
        void nullGameDefaults_throwsIllegalState() {
            // Defensive invariant: createLeague requires gameDefaults for every league, so a null
            // here means a malformed row. The schedule path fails fast instead of NPEing downstream.
            League malformedLeague = league(LEAGUE_ID, LeagueStatus.ACTIVE);
            malformedLeague.setGameDefaults(null);
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(malformedLeague));
            when(seasonRepository.findById(SEASON_ID)).thenReturn(Optional.of(season(SEASON_ID, LEAGUE_ID)));

            assertThatThrownBy(() -> service.createScheduledGame(request(HOME_TEAM_ID, AWAY_TEAM_ID), principal()))
                    .isInstanceOf(IllegalStateException.class);

            verify(gameService, never()).createGame(any(), any());
            verify(eventPublisher, never()).publishEvent(any());
        }
    }

    // -------------------------------------------------------------------------
    // createScheduledGames
    // -------------------------------------------------------------------------

    @Nested
    class CreateScheduledGames {

        private CreateScheduledGameRequest anyRequest() {
            return new CreateScheduledGameRequest(
                    LEAGUE_ID, SEASON_ID, HOME_TEAM_ID, AWAY_TEAM_ID, START_DATE, null, null, GameVisibility.PUBLIC);
        }

        @Test
        void emptyBatch_throwsBatchCapExceeded_withZeroCount() {
            assertThatThrownBy(() -> service.createScheduledGames(List.of(), principal()))
                    .isInstanceOf(BatchCapExceededException.class)
                    .satisfies(ex -> assertThat(((BatchCapExceededException) ex).getSubmittedCount())
                            .isZero());
        }

        @Test
        void nullBatch_throwsBatchCapExceeded_withZeroCount() {
            assertThatThrownBy(() -> service.createScheduledGames(null, principal()))
                    .isInstanceOf(BatchCapExceededException.class)
                    .satisfies(ex -> assertThat(((BatchCapExceededException) ex).getSubmittedCount())
                            .isZero());
        }

        @Test
        void overCap_throwsBatchCapExceeded_with51Count() {
            List<CreateScheduledGameRequest> overCap = new ArrayList<>();
            for (int i = 0; i < 51; i++) {
                overCap.add(anyRequest());
            }
            assertThatThrownBy(() -> service.createScheduledGames(overCap, principal()))
                    .isInstanceOf(BatchCapExceededException.class)
                    .satisfies(ex -> assertThat(((BatchCapExceededException) ex).getSubmittedCount())
                            .isEqualTo(51));
        }

        @Test
        void happyPath_twoSuccessItemsInOrder() {
            Game game1 = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED);
            Game game2 = game(GAME_ID + 1, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED);
            when(self.createScheduledGame(any(), any())).thenReturn(game1).thenReturn(game2);

            CreateScheduledGamesServiceResult result =
                    service.createScheduledGames(List.of(anyRequest(), anyRequest()), principal());

            assertThat(result.results()).hasSize(2);
            assertThat(result.results().get(0)).isInstanceOf(CreateScheduledGamesServiceResult.Item.Success.class);
            assertThat(result.results().get(1)).isInstanceOf(CreateScheduledGamesServiceResult.Item.Success.class);

            CreateScheduledGamesServiceResult.Item.Success s0 = (CreateScheduledGamesServiceResult.Item.Success)
                    result.results().get(0);
            CreateScheduledGamesServiceResult.Item.Success s1 = (CreateScheduledGamesServiceResult.Item.Success)
                    result.results().get(1);
            assertThat(s0.rowIndex()).isZero();
            assertThat(s0.game().getId()).isEqualTo(GAME_ID);
            assertThat(s1.rowIndex()).isEqualTo(1);
            assertThat(s1.game().getId()).isEqualTo(GAME_ID + 1);
        }

        @Test
        void mixedSuccessAndFailure_middleRowFailureDoesNotLeakToSiblings() {
            Game game0 = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED);
            Game game2 = game(GAME_ID + 2, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED);
            when(self.createScheduledGame(any(), any()))
                    .thenReturn(game0)
                    .thenThrow(new LeagueNotFoundException(LEAGUE_ID))
                    .thenReturn(game2);

            List<CreateScheduledGameRequest> requests = List.of(anyRequest(), anyRequest(), anyRequest());
            CreateScheduledGamesServiceResult result = service.createScheduledGames(requests, principal());

            assertThat(result.results()).hasSize(3);
            assertThat(result.results().get(0)).isInstanceOf(CreateScheduledGamesServiceResult.Item.Success.class);
            assertThat(result.results().get(1)).isInstanceOf(CreateScheduledGamesServiceResult.Item.Failure.class);
            assertThat(result.results().get(2)).isInstanceOf(CreateScheduledGamesServiceResult.Item.Success.class);

            CreateScheduledGamesServiceResult.Item.Failure failure = (CreateScheduledGamesServiceResult.Item.Failure)
                    result.results().get(1);
            assertThat(failure.rowIndex()).isEqualTo(1);
            assertThat(failure.error()).isInstanceOf(LeagueNotFoundException.class);
        }
    }

    // -------------------------------------------------------------------------
    // rescheduleGame
    // -------------------------------------------------------------------------

    @Nested
    class RescheduleGame {

        @Test
        void happyPath_updatesStartDateAndPublishesEvent() {
            Game g = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED);
            when(gameRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(g));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));
            when(gameRepository.save(g)).thenReturn(g);

            Game result = service.rescheduleGame(GAME_ID, NEW_START_DATE, principal());

            assertThat(result.getStartDate()).isEqualTo(NEW_START_DATE);

            ArgumentCaptor<GameRescheduledEvent> captor = ArgumentCaptor.forClass(GameRescheduledEvent.class);
            verify(eventPublisher).publishEvent(captor.capture());
            GameRescheduledEvent event = captor.getValue();
            assertThat(event.gameId()).isEqualTo(GAME_ID);
            assertThat(event.leagueId()).isEqualTo(LEAGUE_ID);
            assertThat(event.oldStartDate()).isEqualTo(START_DATE);
            assertThat(event.newStartDate()).isEqualTo(NEW_START_DATE);
            assertThat(event.rescheduledById()).isEqualTo(CREATOR_ID);
        }

        @Test
        void reschedule_locksGameThenReadsBeforeLeagueRoleCheck() {
            Game g = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED);
            when(gameRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(g));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));
            when(gameRepository.save(g)).thenReturn(g);

            service.rescheduleGame(GAME_ID, NEW_START_DATE, principal());

            InOrder order = inOrder(ownerArchiveGate, gameRepository, leagueGameReadGate, permissionContext);
            order.verify(ownerArchiveGate).lockLeagueOfGame(GAME_ID);
            order.verify(gameRepository).findWithLockById(GAME_ID);
            order.verify(leagueGameReadGate).requireReadableLeagueGame(eq(GAME_ID), any());
            order.verify(permissionContext).assertAllowed(any(), any(), any());
            verify(gameRepository, never()).findById(any());
        }

        /** Archived precedes the status check: a CANCELLED game would otherwise say it cannot be rescheduled. */
        @Test
        void archived_admin_throwsLeagueArchived_beforeStatusCheck() {
            Game g = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.CANCELLED);
            when(gameRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(g));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));
            stubArchivedLeagueOfGame();

            assertThatThrownBy(() -> service.rescheduleGame(GAME_ID, NEW_START_DATE, principal()))
                    .isInstanceOfSatisfying(
                            LeagueArchivedException.class,
                            e -> assertThat(e.getLeagueId()).isEqualTo(LEAGUE_ID));

            assertThat(g.getStartDate()).isEqualTo(START_DATE);
            verify(gameRepository, never()).save(any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void archived_roleDenied_throwsInsufficientRole_notArchived() {
            Game g = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED);
            when(gameRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(g));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));
            stubArchivedLeagueOfGame();
            doThrow(new AccessDeniedException("nope")).when(permissionContext).assertAllowed(any(), any(), any());

            assertThatThrownBy(() -> service.rescheduleGame(GAME_ID, NEW_START_DATE, principal()))
                    .isInstanceOf(InsufficientLeagueRoleException.class);

            verify(gameRepository, never()).save(any());
        }

        @Test
        void archived_unreadableGame_throwsGameNotFound_notArchived() {
            Game g = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED);
            when(gameRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(g));
            stubArchivedLeagueOfGame();
            doThrow(new GameNotFoundException(GAME_ID))
                    .when(leagueGameReadGate)
                    .requireReadableLeagueGame(any(), any());

            assertThatThrownBy(() -> service.rescheduleGame(GAME_ID, NEW_START_DATE, principal()))
                    .isInstanceOf(GameNotFoundException.class);

            verify(permissionContext, never()).assertAllowed(any(), any(), any());
            verify(gameRepository, never()).save(any());
        }

        @Test
        void gameNotFound_throwsGameNotFound() {
            when(gameRepository.findWithLockById(GAME_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.rescheduleGame(GAME_ID, NEW_START_DATE, principal()))
                    .isInstanceOf(GameNotFoundException.class);
        }

        @Test
        void unreadableOrCasualGame_throwsGameNotFound_beforeAnyRoleCheck() {
            Game g = game(GAME_ID, null, null, GameStatus.SCHEDULED);
            when(gameRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(g));
            // A casual game has no league, so the gate locks nothing.
            when(ownerArchiveGate.lockLeagueOfGame(GAME_ID)).thenReturn(GameLeagueLock.NONE);
            doThrow(new GameNotFoundException(GAME_ID))
                    .when(leagueGameReadGate)
                    .requireReadableLeagueGame(any(), any());

            assertThatThrownBy(() -> service.rescheduleGame(GAME_ID, NEW_START_DATE, principal()))
                    .isInstanceOf(GameNotFoundException.class);

            verify(permissionContext, never()).assertAllowed(any(), any(), any());
            verify(gameRepository, never()).save(any());
        }

        @Test
        void notScheduled_throwsInvalidScheduleInput() {
            Game g = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.IN_PROGRESS);
            when(gameRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(g));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));

            assertThatThrownBy(() -> service.rescheduleGame(GAME_ID, NEW_START_DATE, principal()))
                    .isInstanceOf(InvalidScheduleInputException.class);
        }

        @Test
        void cerbosDenial_propagates() {
            Game g = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED);
            when(gameRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(g));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));
            doThrow(new AccessDeniedException("nope")).when(permissionContext).assertAllowed(any(), any(), any());

            assertThatThrownBy(() -> service.rescheduleGame(GAME_ID, NEW_START_DATE, principal()))
                    .isInstanceOf(InsufficientLeagueRoleException.class);

            verify(gameRepository, never()).save(any());
        }
    }

    // -------------------------------------------------------------------------
    // forfeitGame
    // -------------------------------------------------------------------------

    @Nested
    class ForfeitGame {

        private TeamInstance winnerTi() {
            return teamInstance(HOME_TI_ID, GAME_ID);
        }

        @Test
        void forfeitGame_locksGameBeforeResult() {
            Game g = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED);
            when(gameRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(g));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));
            when(teamInstanceRepository.findById(HOME_TI_ID)).thenReturn(Optional.of(winnerTi()));
            when(gameRepository.save(g)).thenReturn(g);
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.empty());
            when(gameResultRepository.save(any(GameResult.class))).thenAnswer(inv -> inv.getArgument(0));

            service.forfeitGame(GAME_ID, HOME_TI_ID, principal());

            InOrder order = inOrder(ownerArchiveGate, gameRepository, gameResultRepository);
            order.verify(ownerArchiveGate).lockLeagueOfGame(GAME_ID);
            order.verify(gameRepository).findWithLockById(GAME_ID);
            order.verify(gameResultRepository).findWithLockById(GAME_ID);
            verify(gameRepository, never()).findById(any());
        }

        /** Archived precedes the state checks: a FINALIZED game would otherwise be an invalid transition. */
        @Test
        void archived_admin_throwsLeagueArchived_resultRowNeverLocked() {
            Game g = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.FINALIZED);
            when(gameRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(g));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));
            when(teamInstanceRepository.findById(HOME_TI_ID)).thenReturn(Optional.of(winnerTi()));
            stubArchivedLeagueOfGame();

            assertThatThrownBy(() -> service.forfeitGame(GAME_ID, HOME_TI_ID, principal()))
                    .isInstanceOfSatisfying(
                            LeagueArchivedException.class,
                            e -> assertThat(e.getLeagueId()).isEqualTo(LEAGUE_ID));

            assertThat(g.getGameStatus()).isEqualTo(GameStatus.FINALIZED);
            verify(gameResultRepository, never()).findWithLockById(any());
            verify(gameResultRepository, never()).save(any());
            verify(gameRepository, never()).save(any());
            verify(eventPublisher, never()).publishEvent(any());
            verify(gameEventPublisher, never()).publishResultChanged(any());
        }

        @Test
        void archived_roleDenied_throwsInsufficientRole_notArchived() {
            Game g = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED);
            when(gameRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(g));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));
            stubArchivedLeagueOfGame();
            doThrow(new AccessDeniedException("nope")).when(permissionContext).assertAllowed(any(), any(), any());

            assertThatThrownBy(() -> service.forfeitGame(GAME_ID, HOME_TI_ID, principal()))
                    .isInstanceOf(InsufficientLeagueRoleException.class);

            verify(gameResultRepository, never()).findWithLockById(any());
            verify(gameRepository, never()).save(any());
        }

        @Test
        void archived_unreadableGame_throwsGameNotFound_notArchived() {
            Game g = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED);
            when(gameRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(g));
            stubArchivedLeagueOfGame();
            doThrow(new GameNotFoundException(GAME_ID))
                    .when(leagueGameReadGate)
                    .requireReadableLeagueGame(any(), any());

            assertThatThrownBy(() -> service.forfeitGame(GAME_ID, HOME_TI_ID, principal()))
                    .isInstanceOf(GameNotFoundException.class);

            verify(permissionContext, never()).assertAllowed(any(), any(), any());
            verify(gameResultRepository, never()).findWithLockById(any());
            verify(gameRepository, never()).save(any());
        }

        @Test
        void happyPath_fromScheduled_noPriorResult_newGameResultInserted() {
            Game g = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED);
            when(gameRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(g));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));
            when(teamInstanceRepository.findById(HOME_TI_ID)).thenReturn(Optional.of(winnerTi()));
            when(gameRepository.save(g)).thenReturn(g);
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.empty());
            when(gameResultRepository.save(any(GameResult.class))).thenAnswer(inv -> inv.getArgument(0));

            Game result = service.forfeitGame(GAME_ID, HOME_TI_ID, principal());

            assertThat(result.getGameStatus()).isEqualTo(GameStatus.FORFEITED);

            ArgumentCaptor<GameResult> resultCaptor = ArgumentCaptor.forClass(GameResult.class);
            verify(gameResultRepository).save(resultCaptor.capture());
            GameResult saved = resultCaptor.getValue();
            assertThat(saved.getForfeitWinnerTeamInstanceId()).isEqualTo(HOME_TI_ID);
            assertThat(saved.getReportedById()).isEqualTo(CREATOR_ID);
            assertThat(saved.getConfirmedById()).isEqualTo(CREATOR_ID);

            ArgumentCaptor<GameForfeitedEvent> eventCaptor = ArgumentCaptor.forClass(GameForfeitedEvent.class);
            verify(eventPublisher).publishEvent(eventCaptor.capture());
            assertThat(eventCaptor.getValue().winnerTeamInstanceId()).isEqualTo(HOME_TI_ID);
            assertThat(eventCaptor.getValue().forfeitedById()).isEqualTo(CREATOR_ID);
        }

        @Test
        void forfeitGame_publishesResultChangedOnce() {
            Game g = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED);
            when(gameRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(g));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));
            when(teamInstanceRepository.findById(HOME_TI_ID)).thenReturn(Optional.of(winnerTi()));
            when(gameRepository.save(g)).thenReturn(g);
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.empty());
            when(gameResultRepository.save(any(GameResult.class))).thenAnswer(inv -> inv.getArgument(0));

            service.forfeitGame(GAME_ID, HOME_TI_ID, principal());

            verify(gameEventPublisher, times(1)).publishResultChanged(GAME_ID);
        }

        @Test
        void happyPath_fromInProgress_withPriorReport_upsertsSameRow() {
            Game g = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.IN_PROGRESS);
            when(gameRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(g));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));
            when(teamInstanceRepository.findById(HOME_TI_ID)).thenReturn(Optional.of(winnerTi()));
            when(gameRepository.save(g)).thenReturn(g);

            // B1 regression: pre-existing GameResult row returned from findWithLockById
            GameResult existingResult = new GameResult();
            existingResult.setId(GAME_ID);
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(existingResult));
            when(gameResultRepository.save(any(GameResult.class))).thenAnswer(inv -> inv.getArgument(0));

            service.forfeitGame(GAME_ID, HOME_TI_ID, principal());

            ArgumentCaptor<GameResult> resultCaptor = ArgumentCaptor.forClass(GameResult.class);
            verify(gameResultRepository).save(resultCaptor.capture());
            GameResult saved = resultCaptor.getValue();
            // Must be the SAME instance (not a new object) — the upsert mutated the existing row
            assertThat(saved).isSameAs(existingResult);
            assertThat(saved.getForfeitWinnerTeamInstanceId()).isEqualTo(HOME_TI_ID);
        }

        @Test
        void happyPath_fromComplete_becomesForfeited() {
            Game g = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.COMPLETE);
            when(gameRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(g));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));
            when(teamInstanceRepository.findById(HOME_TI_ID)).thenReturn(Optional.of(winnerTi()));
            when(gameRepository.save(g)).thenReturn(g);
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.empty());
            when(gameResultRepository.save(any(GameResult.class))).thenAnswer(inv -> inv.getArgument(0));

            Game result = service.forfeitGame(GAME_ID, HOME_TI_ID, principal());

            assertThat(result.getGameStatus()).isEqualTo(GameStatus.FORFEITED);
        }

        @Test
        void alreadyForfeited_throwsInvalidGameStatusTransition() {
            Game g = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.FORFEITED);
            when(gameRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(g));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));
            when(teamInstanceRepository.findById(HOME_TI_ID)).thenReturn(Optional.of(winnerTi()));

            assertThatThrownBy(() -> service.forfeitGame(GAME_ID, HOME_TI_ID, principal()))
                    .isInstanceOf(InvalidGameStatusTransitionException.class);
        }

        @Test
        void alreadyCancelled_throwsInvalidGameStatusTransition() {
            Game g = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.CANCELLED);
            when(gameRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(g));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));
            when(teamInstanceRepository.findById(HOME_TI_ID)).thenReturn(Optional.of(winnerTi()));

            assertThatThrownBy(() -> service.forfeitGame(GAME_ID, HOME_TI_ID, principal()))
                    .isInstanceOf(InvalidGameStatusTransitionException.class);
        }

        @Test
        void finalized_throwsInvalidGameStatusTransition() {
            Game g = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.FINALIZED);
            when(gameRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(g));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));
            when(teamInstanceRepository.findById(HOME_TI_ID)).thenReturn(Optional.of(winnerTi()));

            assertThatThrownBy(() -> service.forfeitGame(GAME_ID, HOME_TI_ID, principal()))
                    .isInstanceOf(InvalidGameStatusTransitionException.class);
        }

        @Test
        void gameNotFound_throwsGameNotFound() {
            when(gameRepository.findWithLockById(GAME_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.forfeitGame(GAME_ID, HOME_TI_ID, principal()))
                    .isInstanceOf(GameNotFoundException.class);
        }

        @Test
        void unreadableOrCasualGame_throwsGameNotFound_beforeRoleCheckAndWrites() {
            Game g = game(GAME_ID, null, null, GameStatus.SCHEDULED);
            when(gameRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(g));
            // A casual game has no league, so the gate locks nothing.
            when(ownerArchiveGate.lockLeagueOfGame(GAME_ID)).thenReturn(GameLeagueLock.NONE);
            doThrow(new GameNotFoundException(GAME_ID))
                    .when(leagueGameReadGate)
                    .requireReadableLeagueGame(any(), any());

            assertThatThrownBy(() -> service.forfeitGame(GAME_ID, HOME_TI_ID, principal()))
                    .isInstanceOf(GameNotFoundException.class);

            verify(permissionContext, never()).assertAllowed(any(), any(), any());
            verify(gameResultRepository, never()).findWithLockById(any());
            verify(gameRepository, never()).save(any());
        }

        @Test
        void confirmedResultRow_throwsInvalidGameStatusTransition_withoutWrites() {
            Game g = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.COMPLETE);
            when(gameRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(g));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));
            GameResult confirmed = new GameResult();
            confirmed.setId(GAME_ID);
            confirmed.setConfirmedAt(Instant.parse("2026-06-01T20:00:00Z"));
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(confirmed));

            assertThatThrownBy(() -> service.forfeitGame(GAME_ID, HOME_TI_ID, principal()))
                    .isInstanceOfSatisfying(
                            InvalidGameStatusTransitionException.class,
                            e -> assertThat(e.getCurrentStatus()).isEqualTo(GameStatus.COMPLETE));

            verify(gameRepository, never()).save(any());
            verify(gameResultRepository, never()).save(any());
        }

        @Test
        void winnerTiNotFound_throwsTeamInstanceNotFound() {
            Game g = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED);
            when(gameRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(g));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));
            when(teamInstanceRepository.findById(HOME_TI_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.forfeitGame(GAME_ID, HOME_TI_ID, principal()))
                    .isInstanceOf(TeamInstanceNotFoundException.class);
        }

        @Test
        void winnerTiNotOnGame_throwsInvalidScheduleInput() {
            Game g = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED);
            when(gameRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(g));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));
            // TI belongs to a different game
            TeamInstance wrongGameTi = teamInstance(HOME_TI_ID, GAME_ID + 999);
            when(teamInstanceRepository.findById(HOME_TI_ID)).thenReturn(Optional.of(wrongGameTi));

            assertThatThrownBy(() -> service.forfeitGame(GAME_ID, HOME_TI_ID, principal()))
                    .isInstanceOf(InvalidScheduleInputException.class);
        }

        @Test
        void winnerTiHasNullGame_throwsInvalidScheduleInput() {
            Game g = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED);
            when(gameRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(g));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));
            TeamInstance nullGameTi = new TeamInstance();
            nullGameTi.setId(HOME_TI_ID);
            nullGameTi.setGame(null);
            when(teamInstanceRepository.findById(HOME_TI_ID)).thenReturn(Optional.of(nullGameTi));

            assertThatThrownBy(() -> service.forfeitGame(GAME_ID, HOME_TI_ID, principal()))
                    .isInstanceOf(InvalidScheduleInputException.class);
        }
    }

    // -------------------------------------------------------------------------
    // refreshTeamInstanceFromTeam
    // -------------------------------------------------------------------------

    @Nested
    class RefreshTeamInstanceFromTeam {

        private TeamInstance tiWithSource(Long tiId, Long gameId, Long sourceTeamId) {
            TeamInstance ti = teamInstance(tiId, gameId);
            ti.setSourceTeamId(sourceTeamId);
            // Set leagueId on the game the TI references
            ti.getGame().setLeagueId(LEAGUE_ID);
            return ti;
        }

        @Test
        void happyPath_updatesNameColorRosterAndPublishesEvent() {
            TeamInstance ti = tiWithSource(HOME_TI_ID, GAME_ID, HOME_TEAM_ID);
            when(teamInstanceRepository.findById(HOME_TI_ID)).thenReturn(Optional.of(ti));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));
            LeagueTeam sourceTeam = team(HOME_TEAM_ID, SEASON_ID);
            sourceTeam.setName("Updated Name");
            sourceTeam.setColor("red");
            when(teamRepository.findById(HOME_TEAM_ID)).thenReturn(Optional.of(sourceTeam));
            when(teamInstanceRepository.save(ti)).thenReturn(ti);

            TeamInstance result = service.refreshTeamInstanceFromTeam(HOME_TI_ID, principal());

            assertThat(result.getName()).isEqualTo("Updated Name");
            assertThat(result.getColor()).isEqualTo("red");

            ArgumentCaptor<TeamInstanceRefreshedFromTemplateEvent> captor =
                    ArgumentCaptor.forClass(TeamInstanceRefreshedFromTemplateEvent.class);
            verify(eventPublisher).publishEvent(captor.capture());
            assertThat(captor.getValue().teamInstanceId()).isEqualTo(HOME_TI_ID);
            assertThat(captor.getValue().sourceTeamId()).isEqualTo(HOME_TEAM_ID);
            assertThat(captor.getValue().gameId()).isEqualTo(GAME_ID);
            assertThat(captor.getValue().refreshedById()).isEqualTo(CREATOR_ID);
        }

        @Test
        void tiNotFound_throwsTeamInstanceNotFound() {
            when(teamInstanceRepository.findById(HOME_TI_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.refreshTeamInstanceFromTeam(HOME_TI_ID, principal()))
                    .isInstanceOf(TeamInstanceNotFoundException.class);
        }

        @Test
        void tiNoSourceTeamId_throwsInvalidScheduleInput() {
            TeamInstance ti = teamInstance(HOME_TI_ID, GAME_ID);
            ti.setSourceTeamId(null);
            ti.getGame().setLeagueId(LEAGUE_ID);
            when(teamInstanceRepository.findById(HOME_TI_ID)).thenReturn(Optional.of(ti));

            assertThatThrownBy(() -> service.refreshTeamInstanceFromTeam(HOME_TI_ID, principal()))
                    .isInstanceOf(InvalidScheduleInputException.class);
        }

        @Test
        void tiNotInLeagueGame_nullGame_throwsInvalidScheduleInput() {
            TeamInstance ti = new TeamInstance();
            ti.setId(HOME_TI_ID);
            ti.setSourceTeamId(HOME_TEAM_ID);
            ti.setGame(null);
            when(teamInstanceRepository.findById(HOME_TI_ID)).thenReturn(Optional.of(ti));

            assertThatThrownBy(() -> service.refreshTeamInstanceFromTeam(HOME_TI_ID, principal()))
                    .isInstanceOf(InvalidScheduleInputException.class);
        }

        @Test
        void tiNotInLeagueGame_nullLeagueId_throwsInvalidScheduleInput() {
            TeamInstance ti = teamInstance(HOME_TI_ID, GAME_ID);
            ti.setSourceTeamId(HOME_TEAM_ID);
            ti.getGame().setLeagueId(null);
            when(teamInstanceRepository.findById(HOME_TI_ID)).thenReturn(Optional.of(ti));

            assertThatThrownBy(() -> service.refreshTeamInstanceFromTeam(HOME_TI_ID, principal()))
                    .isInstanceOf(InvalidScheduleInputException.class);
        }

        @Test
        void sourceTeamNotFound_throwsLeagueTeamNotFound() {
            TeamInstance ti = tiWithSource(HOME_TI_ID, GAME_ID, HOME_TEAM_ID);
            when(teamInstanceRepository.findById(HOME_TI_ID)).thenReturn(Optional.of(ti));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));
            when(teamRepository.findById(HOME_TEAM_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.refreshTeamInstanceFromTeam(HOME_TI_ID, principal()))
                    .isInstanceOf(LeagueTeamNotFoundException.class);
        }

        @Test
        void cerbosDenial_propagates() {
            TeamInstance ti = tiWithSource(HOME_TI_ID, GAME_ID, HOME_TEAM_ID);
            when(teamInstanceRepository.findById(HOME_TI_ID)).thenReturn(Optional.of(ti));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));
            doThrow(new AccessDeniedException("nope")).when(permissionContext).assertAllowed(any(), any(), any());

            assertThatThrownBy(() -> service.refreshTeamInstanceFromTeam(HOME_TI_ID, principal()))
                    .isInstanceOf(InsufficientLeagueRoleException.class);

            verify(teamInstanceRepository, never()).save(any());
        }

        @Test
        void archived_admin_throwsLeagueArchived_teamInstanceUnchanged() {
            TeamInstance ti = tiWithSource(HOME_TI_ID, GAME_ID, HOME_TEAM_ID);
            ti.setName("Team " + HOME_TEAM_ID);
            when(teamInstanceRepository.findById(HOME_TI_ID)).thenReturn(Optional.of(ti));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));
            stubArchivedLeague();

            assertThatThrownBy(() -> service.refreshTeamInstanceFromTeam(HOME_TI_ID, principal()))
                    .isInstanceOfSatisfying(
                            LeagueArchivedException.class,
                            e -> assertThat(e.getLeagueId()).isEqualTo(LEAGUE_ID));

            InOrder order = inOrder(permissionContext, ownerArchiveGate);
            order.verify(permissionContext).assertAllowed(any(), any(), any());
            order.verify(ownerArchiveGate).requireNotArchived(OwnerType.LEAGUE, LEAGUE_ID);
            assertThat(ti.getName()).isEqualTo("Team " + HOME_TEAM_ID);
            verify(teamRepository, never()).findById(any());
            verify(teamInstanceRepository, never()).save(any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void archived_roleDenied_throwsInsufficientRole_gateNeverCalled() {
            TeamInstance ti = tiWithSource(HOME_TI_ID, GAME_ID, HOME_TEAM_ID);
            when(teamInstanceRepository.findById(HOME_TI_ID)).thenReturn(Optional.of(ti));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));
            stubArchivedLeague();
            doThrow(new AccessDeniedException("nope")).when(permissionContext).assertAllowed(any(), any(), any());

            assertThatThrownBy(() -> service.refreshTeamInstanceFromTeam(HOME_TI_ID, principal()))
                    .isInstanceOf(InsufficientLeagueRoleException.class);

            verify(ownerArchiveGate, never()).requireNotArchived(any(), any());
            verify(teamInstanceRepository, never()).save(any());
        }

        /** The input checks that run before authorization still come first (O-A2b1-2). */
        @Test
        void archived_noSourceTeam_throwsInvalidScheduleInput_notArchived() {
            TeamInstance ti = tiWithSource(HOME_TI_ID, GAME_ID, null);
            when(teamInstanceRepository.findById(HOME_TI_ID)).thenReturn(Optional.of(ti));
            stubArchivedLeague();

            assertThatThrownBy(() -> service.refreshTeamInstanceFromTeam(HOME_TI_ID, principal()))
                    .isInstanceOf(InvalidScheduleInputException.class);

            verify(ownerArchiveGate, never()).requireNotArchived(any(), any());
            verify(teamInstanceRepository, never()).save(any());
        }
    }
}
