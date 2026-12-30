package com.wilton.playground.league.competition.service.impl;

import static com.wilton.playground.core.service.GameParentLocks.locked;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.domain.sport.TennisFormat;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.GameSideService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.core.service.dto.sport.BasketballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.TennisGameMetadataRequest;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueStatus;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.event.GameScheduledEvent;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRosterRepository;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGameRequest;
import com.wilton.playground.league.exception.ArchivedLeagueTeamException;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.exception.InvalidScheduleInputException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.LeagueNotFoundException;
import com.wilton.playground.league.exception.LeagueTeamNotFoundException;
import com.wilton.playground.league.exception.SeasonNotFoundException;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;

class ScheduledGameCreatorTest {

    private static final Long CREATOR_ID = 7L;
    private static final Long ORG_ID = 42L;
    private static final Long LEAGUE_ID = 100L;
    private static final Long OTHER_LEAGUE_ID = 200L;
    private static final Long SEASON_ID = 10L;
    private static final Long HOME_TEAM_ID = 50L;
    private static final Long AWAY_TEAM_ID = 51L;
    private static final Long GAME_ID = 300L;
    private static final LocalDateTime LOCAL_START = LocalDateTime.parse("2026-06-01T14:00");
    private static final Instant START_DATE = Instant.parse("2026-06-01T18:00:00Z");

    @Mock
    private LeagueRepository leagueRepository;

    @Mock
    private SeasonRepository seasonRepository;

    @Mock
    private LeagueTeamRepository teamRepository;

    @Mock
    private LeagueTeamRosterRepository rosterRepository;

    @Mock
    private GameService gameService;

    @Mock
    private GameWriteGate gameWriteGate;

    @Mock
    private GameSideService gameSideService;

    @Mock
    private LeaguePermissionContext permissionContext;

    @Mock
    private OwnerArchiveGate ownerArchiveGate;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    private ScheduledGameCreator creator;
    private LockedGame lockedGame;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        creator = new ScheduledGameCreator(
                leagueRepository,
                seasonRepository,
                teamRepository,
                rosterRepository,
                gameService,
                gameWriteGate,
                gameSideService,
                permissionContext,
                ownerArchiveGate,
                eventPublisher);
        lockedGame = locked(game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED));
        when(gameWriteGate.lockForWrite(GAME_ID)).thenReturn(Optional.of(lockedGame));
    }

    private static PlaygroundPrincipal principal() {
        return TestConstants.principal(CREATOR_ID);
    }

    private League league(Long leagueId, LeagueStatus status) {
        League l = new League();
        l.setId(leagueId);
        l.setOrganizationId(ORG_ID);
        l.setName("League " + leagueId);
        l.setSportType(SportType.BASKETBALL);
        l.setVisibility(LeagueVisibility.PUBLIC);
        l.setArchivedAt(status == LeagueStatus.ARCHIVED ? Instant.EPOCH : null);
        l.setTimezone("America/New_York");
        l.setGameDefaults(new BasketballGameMetadataRequest(BasketballFormat.FIVE_ON_FIVE, 4));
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

    private void stubArchivedLeague() {
        doThrow(new LeagueArchivedException(LEAGUE_ID))
                .when(ownerArchiveGate)
                .requireNotArchived(OwnerType.LEAGUE, LEAGUE_ID);
    }

    private void denyLeagueAdmin() {
        doThrow(new InsufficientLeagueRoleException(LEAGUE_ID, "LEAGUE_ADMIN"))
                .when(permissionContext)
                .assertLeagueAdmin(any(), any(), any());
    }

    @Nested
    class Create {

        private CreateScheduledGameRequest request(Long homeTeamId, Long awayTeamId) {
            return new CreateScheduledGameRequest(
                    LEAGUE_ID, SEASON_ID, homeTeamId, awayTeamId, LOCAL_START, null, null, GameVisibility.PUBLIC);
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
            when(seasonRepository.findById(SEASON_ID)).thenReturn(Optional.of(season(SEASON_ID, LEAGUE_ID)));
        }

        @Test
        void happyPath_returnsGameAndPublishesEvent() {
            stubLeagueAndSeason();
            stubTeams();
            Game created = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED);
            when(gameService.createGame(any(), any())).thenReturn(created);

            Game result = creator.create(request(HOME_TEAM_ID, AWAY_TEAM_ID), principal());

            assertThat(result.getId()).isEqualTo(GAME_ID);
            verify(gameSideService, times(2)).addSide(same(lockedGame), any(), any());
            ArgumentCaptor<CreateGameRequest> sent = ArgumentCaptor.forClass(CreateGameRequest.class);
            verify(gameService).createGame(sent.capture(), any());
            assertThat(sent.getValue().getLocalStart()).isEqualTo(LOCAL_START);
            assertThat(sent.getValue().getTimeZone()).isEqualTo("America/New_York");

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

            creator.create(request(HOME_TEAM_ID, AWAY_TEAM_ID), principal());

            verify(seasonRepository, times(1)).findById(SEASON_ID);
        }

        @Test
        void unpinnedSeason_sharedByBothTeams_fetchedOnce() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));
            when(teamRepository.findById(HOME_TEAM_ID)).thenReturn(Optional.of(team(HOME_TEAM_ID, SEASON_ID)));
            when(teamRepository.findById(AWAY_TEAM_ID)).thenReturn(Optional.of(team(AWAY_TEAM_ID, SEASON_ID)));
            when(seasonRepository.findById(SEASON_ID)).thenReturn(Optional.of(season(SEASON_ID, LEAGUE_ID)));
            when(gameService.createGame(any(), any()))
                    .thenReturn(game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED));

            CreateScheduledGameRequest noSeasonRequest = new CreateScheduledGameRequest(
                    LEAGUE_ID, null, HOME_TEAM_ID, AWAY_TEAM_ID, LOCAL_START, null, null, GameVisibility.PUBLIC);
            creator.create(noSeasonRequest, principal());

            verify(seasonRepository, times(1)).findById(SEASON_ID);
        }

        @Test
        void homeAwaySame_throwsInvalidScheduleInput() {
            assertThatThrownBy(() -> creator.create(request(HOME_TEAM_ID, HOME_TEAM_ID), principal()))
                    .isInstanceOf(InvalidScheduleInputException.class);

            verify(leagueRepository, never()).findById(any());
            verify(ownerArchiveGate, never()).requireNotArchived(any(), any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void leagueNotFound_throwsLeagueNotFound() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> creator.create(request(HOME_TEAM_ID, AWAY_TEAM_ID), principal()))
                    .isInstanceOf(LeagueNotFoundException.class);
        }

        @Test
        void leagueArchived_throwsLeagueArchived() {
            stubLeagueAndSeason();
            stubArchivedLeague();

            assertThatThrownBy(() -> creator.create(request(HOME_TEAM_ID, AWAY_TEAM_ID), principal()))
                    .isInstanceOfSatisfying(
                            LeagueArchivedException.class,
                            e -> assertThat(e.getLeagueId()).isEqualTo(LEAGUE_ID));

            InOrder order = inOrder(permissionContext, ownerArchiveGate);
            order.verify(permissionContext).assertLeagueAdmin(any(), any(), any());
            order.verify(ownerArchiveGate).requireNotArchived(OwnerType.LEAGUE, LEAGUE_ID);
            verify(seasonRepository, never()).findById(any());
            verify(gameService, never()).createGame(any(), any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void archivedEntity_gatePasses_schedules() {
            stubTeams();
            when(leagueRepository.findById(LEAGUE_ID))
                    .thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ARCHIVED)));
            when(gameService.createGame(any(), any()))
                    .thenReturn(game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED));

            Game result = creator.create(request(HOME_TEAM_ID, AWAY_TEAM_ID), principal());

            assertThat(result.getId()).isEqualTo(GAME_ID);
            InOrder order = inOrder(permissionContext, ownerArchiveGate, seasonRepository, gameService);
            order.verify(permissionContext).assertLeagueAdmin(any(), any(), any());
            order.verify(ownerArchiveGate).requireNotArchived(OwnerType.LEAGUE, LEAGUE_ID);
            order.verify(seasonRepository).findById(SEASON_ID);
            order.verify(gameService).createGame(any(), any());
        }

        @Test
        void archived_nonAdmin_throwsInsufficientRole_notArchived() {
            when(leagueRepository.findById(LEAGUE_ID))
                    .thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ARCHIVED)));
            stubArchivedLeague();
            denyLeagueAdmin();

            assertThatThrownBy(() -> creator.create(request(HOME_TEAM_ID, AWAY_TEAM_ID), principal()))
                    .isInstanceOf(InsufficientLeagueRoleException.class);

            verify(ownerArchiveGate, never()).requireNotArchived(any(), any());
        }

        @Test
        void cerbosDenial_propagates() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));
            denyLeagueAdmin();

            assertThatThrownBy(() -> creator.create(request(HOME_TEAM_ID, AWAY_TEAM_ID), principal()))
                    .isInstanceOf(InsufficientLeagueRoleException.class)
                    .satisfies(thrown -> assertThat(((InsufficientLeagueRoleException) thrown).getLeagueId())
                            .isEqualTo(LEAGUE_ID));

            verify(permissionContext)
                    .assertLeagueAdmin(
                            any(),
                            argThat(league -> LEAGUE_ID.equals(league.getId())),
                            eq(PlaygroundResourceAction.UPDATE));
            verify(gameService, never()).createGame(any(), any());
        }

        @Test
        void seasonNotFound_throwsSeasonNotFound() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));
            when(seasonRepository.findById(SEASON_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> creator.create(request(HOME_TEAM_ID, AWAY_TEAM_ID), principal()))
                    .isInstanceOf(SeasonNotFoundException.class);
        }

        @Test
        void seasonNotInLeague_throwsInvalidScheduleInput() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));
            when(seasonRepository.findById(SEASON_ID)).thenReturn(Optional.of(season(SEASON_ID, OTHER_LEAGUE_ID)));

            assertThatThrownBy(() -> creator.create(request(HOME_TEAM_ID, AWAY_TEAM_ID), principal()))
                    .isInstanceOf(InvalidScheduleInputException.class);
        }

        @Test
        void teamNotFound_throwsLeagueTeamNotFound() {
            stubLeagueAndSeason();
            when(teamRepository.findById(HOME_TEAM_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> creator.create(request(HOME_TEAM_ID, AWAY_TEAM_ID), principal()))
                    .isInstanceOf(LeagueTeamNotFoundException.class);
        }

        @Test
        void teamArchived_throwsArchivedLeagueTeam() {
            stubLeagueAndSeason();
            LeagueTeam archivedTeam = team(HOME_TEAM_ID, SEASON_ID);
            archivedTeam.setArchivedAt(Instant.parse("2026-01-01T00:00:00Z"));
            when(teamRepository.findById(HOME_TEAM_ID)).thenReturn(Optional.of(archivedTeam));

            assertThatThrownBy(() -> creator.create(request(HOME_TEAM_ID, AWAY_TEAM_ID), principal()))
                    .isInstanceOf(ArchivedLeagueTeamException.class);
        }

        @Test
        void teamNotInSeason_throwsInvalidScheduleInput() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));
            when(seasonRepository.findById(SEASON_ID)).thenReturn(Optional.of(season(SEASON_ID, LEAGUE_ID)));
            Long otherSeasonId = 99L;
            LeagueTeam homeWrongSeason = team(HOME_TEAM_ID, otherSeasonId);
            when(teamRepository.findById(HOME_TEAM_ID)).thenReturn(Optional.of(homeWrongSeason));

            assertThatThrownBy(() -> creator.create(request(HOME_TEAM_ID, AWAY_TEAM_ID), principal()))
                    .isInstanceOf(InvalidScheduleInputException.class);
        }

        @Test
        void teamNotInLeague_throwsInvalidScheduleInput() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LEAGUE_ID, LeagueStatus.ACTIVE)));
            CreateScheduledGameRequest noSeasonRequest = new CreateScheduledGameRequest(
                    LEAGUE_ID, null, HOME_TEAM_ID, AWAY_TEAM_ID, LOCAL_START, null, null, GameVisibility.PUBLIC);
            LeagueTeam homeTeam = team(HOME_TEAM_ID, SEASON_ID);
            when(teamRepository.findById(HOME_TEAM_ID)).thenReturn(Optional.of(homeTeam));
            when(seasonRepository.findById(SEASON_ID)).thenReturn(Optional.of(season(SEASON_ID, OTHER_LEAGUE_ID)));

            assertThatThrownBy(() -> creator.create(noSeasonRequest, principal()))
                    .isInstanceOf(InvalidScheduleInputException.class);
        }

        @Test
        void nullGameDefaults_throwsIllegalState() {
            League malformedLeague = league(LEAGUE_ID, LeagueStatus.ACTIVE);
            malformedLeague.setGameDefaults(null);
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(malformedLeague));
            when(seasonRepository.findById(SEASON_ID)).thenReturn(Optional.of(season(SEASON_ID, LEAGUE_ID)));

            assertThatThrownBy(() -> creator.create(request(HOME_TEAM_ID, AWAY_TEAM_ID), principal()))
                    .isInstanceOf(IllegalStateException.class);

            verify(gameService, never()).createGame(any(), any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void singlesFormatLeague_throwsInvalidScheduleInput_afterAuthAndArchiveGate_noGameCreated() {
            League singlesLeague = league(LEAGUE_ID, LeagueStatus.ACTIVE);
            singlesLeague.setGameDefaults(new TennisGameMetadataRequest(TennisFormat.SINGLES, 3, null));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(singlesLeague));
            when(seasonRepository.findById(SEASON_ID)).thenReturn(Optional.of(season(SEASON_ID, LEAGUE_ID)));

            assertThatThrownBy(() -> creator.create(request(HOME_TEAM_ID, AWAY_TEAM_ID), principal()))
                    .isInstanceOf(InvalidScheduleInputException.class)
                    .hasMessage("Scheduled league games need a team format");

            InOrder order = inOrder(permissionContext, ownerArchiveGate);
            order.verify(permissionContext).assertLeagueAdmin(any(), any(), any());
            order.verify(ownerArchiveGate).requireNotArchived(OwnerType.LEAGUE, LEAGUE_ID);
            verify(gameService, never()).createGame(any(), any());
            verify(gameSideService, never()).addSide(any(), any(), any());
            verify(eventPublisher, never()).publishEvent(any());
        }
    }
}
