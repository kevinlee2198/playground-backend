package com.wilton.playground.league.ical.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wilton.playground.common.domain.geo.Address;
import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.domain.geo.PlaceDetails;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.service.GamePlaces;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.Venues;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.repository.GameSeriesRepository;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.casual.service.GameSeriesService;
import com.wilton.playground.league.casual.service.dto.GameSeriesOccurrence;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.competition.domain.Organization;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.OrganizationRepository;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.ical.config.IcalProperties;
import com.wilton.playground.league.ical.service.IcalFeedTokenCodec;
import com.wilton.playground.league.ical.service.dto.IcalCalendar;
import com.wilton.playground.league.ical.service.dto.IcalEvent;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.user.service.UserIcalTokenService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.slf4j.LoggerFactory;

class IcalFeedServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-05-01T12:00:00Z");
    private static final String BASE = "https://app.test";
    private static final Long USER_ID = 7L;
    private static final Long ORG_ID = 1L;
    private static final Long LEAGUE_ID = 10L;
    private static final Long GROUP_ID = 20L;
    private static final Long SERIES_ID = 30L;
    private static final String ICAL_TOKEN = "ical-secret";

    @Mock
    private UserIcalTokenService userIcalTokenService;

    @Mock
    private OrganizationRepository organizationRepository;

    @Mock
    private LeagueRepository leagueRepository;

    @Mock
    private SeasonRepository seasonRepository;

    @Mock
    private GroupRepository groupRepository;

    @Mock
    private GameSeriesRepository gameSeriesRepository;

    @Mock
    private GameSeriesService gameSeriesService;

    @Mock
    private GameService gameService;

    @Mock
    private GamePlaces gamePlaces;

    @Mock
    private Venues venues;

    @Mock
    private GameRepository gameRepository;

    @Mock
    private TeamInstanceRepository teamInstanceRepository;

    @Mock
    private LeaguePermissionContext permissionContext;

    private final IcalFeedTokenCodec codec =
            new IcalFeedTokenCodec(new IcalProperties(Map.of("v1", "0123456789abcdef0123456789abcdef")));

    private final String leagueToken = codec.issue(USER_ID, OwnerType.LEAGUE, LEAGUE_ID, ICAL_TOKEN);

    private final String groupToken = codec.issue(USER_ID, OwnerType.GROUP, GROUP_ID, ICAL_TOKEN);

    private IcalFeedServiceImpl service;
    private ListAppender<ILoggingEvent> logs;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new IcalFeedServiceImpl(
                userIcalTokenService,
                codec,
                organizationRepository,
                leagueRepository,
                seasonRepository,
                groupRepository,
                gameSeriesRepository,
                gameSeriesService,
                gameService,
                gamePlaces,
                venues,
                gameRepository,
                teamInstanceRepository,
                permissionContext,
                BASE,
                Clock.fixed(NOW, ZoneOffset.UTC));
        when(permissionContext.leagueResource(any(League.class))).thenCallRealMethod();
        when(permissionContext.leagueResource(anyLong(), anyLong(), any(LeagueVisibility.class)))
                .thenCallRealMethod();
        when(userIcalTokenService.findIcalToken(USER_ID)).thenReturn(Optional.of(ICAL_TOKEN));
        logs = new ListAppender<>();
        logs.start();
        serviceLogger().addAppender(logs);
    }

    @AfterEach
    void detachLogs() {
        serviceLogger().detachAppender(logs);
    }

    private static Logger serviceLogger() {
        return (Logger) LoggerFactory.getLogger(IcalFeedServiceImpl.class);
    }

    private void allow(boolean allowed) {
        when(permissionContext.isAllowed(any(), any(), eq(PlaygroundResourceAction.READ)))
                .thenReturn(allowed);
    }

    private void verifyReadAs(Long principalId) {
        verify(permissionContext)
                .isAllowed(argThat(p -> p.id().equals(principalId)), any(), eq(PlaygroundResourceAction.READ));
    }

    private void verifyReadAsAVisitor() {
        verify(permissionContext).isAllowed(isNull(), any(), eq(PlaygroundResourceAction.READ));
    }

    private void assertSingleInfoLog(String expected, String token) {
        assertThat(logs.list).hasSize(1);
        ILoggingEvent event = logs.list.getFirst();
        assertThat(event.getLevel()).isEqualTo(Level.INFO);
        assertThat(event.getFormattedMessage()).isEqualTo(expected);
        if (token != null) {
            assertThat(event.getFormattedMessage()).doesNotContain(token);
            assertThat(event.getFormattedMessage()).doesNotContain(token.substring(token.lastIndexOf('.') + 1));
        }
    }

    private static Game game(Long id, Instant start, GameStatus status) {
        Game game = new Game();
        game.setId(id);
        game.setStartDate(start);
        game.setGameStatus(status);
        game.setSportType(SportType.BASKETBALL);
        return game;
    }

    private static TeamInstance team(Long id, Game game, String name) {
        TeamInstance team = new TeamInstance();
        team.setId(id);
        team.setGame(game);
        team.setName(name);
        return team;
    }

    @Nested
    class LeagueFeed {

        private League league;

        @BeforeEach
        void stubLeague() {
            Organization org = new Organization();
            org.setId(ORG_ID);
            league = new League();
            league.setId(LEAGUE_ID);
            league.setOrganizationId(ORG_ID);
            league.setName("Metro Hoops");
            league.setTimezone("America/Chicago");
            league.setVisibility(LeagueVisibility.UNLISTED);
            when(organizationRepository.findBySlug("metro")).thenReturn(Optional.of(org));
            when(leagueRepository.findByOrganizationIdAndSlug(ORG_ID, "hoops")).thenReturn(Optional.of(league));
        }

        @Test
        void unknownOrganization_isEmpty_withoutAnAccessCheck() {
            assertThat(service.leagueFeed(leagueToken, "nope", "hoops")).isSameAs(IcalCalendar.empty());
            verify(permissionContext, never()).isAllowed(any(), any(), any());
        }

        @Test
        void unknownLeague_isEmpty() {
            assertThat(service.leagueFeed(leagueToken, "metro", "nope")).isSameAs(IcalCalendar.empty());
        }

        @Test
        void unknownSlug_neverLoadsIcalToken() {
            service.leagueFeed(leagueToken, "nope", "hoops");
            service.leagueFeed(leagueToken, "metro", "nope");
            service.groupFeed(groupToken, "nope");

            verify(userIcalTokenService, never()).findIcalToken(any());
            assertThat(logs.list).isEmpty();
        }

        @Test
        void validScopedToken_readsAsUser() {
            allow(true);

            service.leagueFeed(leagueToken, "metro", "hoops");

            verifyReadAs(USER_ID);
            assertThat(logs.list).isEmpty();
        }

        @Test
        void tokenForOtherOwner_readsAsAnonymous() {
            allow(false);
            String otherLeague = codec.issue(USER_ID, OwnerType.LEAGUE, 99L, ICAL_TOKEN);

            assertThat(service.leagueFeed(otherLeague, "metro", "hoops")).isSameAs(IcalCalendar.empty());

            verifyReadAsAVisitor();
            assertSingleInfoLog("ical_feed_token_rejected userId=7 kind=LEAGUE reason=MAC_MISMATCH", otherLeague);
        }

        @Test
        void tokenForOtherKind_readsAsAnonymous() {
            allow(false);
            String groupWithLeagueId = codec.issue(USER_ID, OwnerType.GROUP, LEAGUE_ID, ICAL_TOKEN);

            service.leagueFeed(groupWithLeagueId, "metro", "hoops");

            verifyReadAsAVisitor();
            assertSingleInfoLog("ical_feed_token_rejected userId=7 kind=LEAGUE reason=MAC_MISMATCH", groupWithLeagueId);
        }

        @Test
        void rawIcalToken_readsAsAnonymous() {
            allow(false);

            service.leagueFeed(ICAL_TOKEN, "metro", "hoops");

            verifyReadAsAVisitor();
            verify(userIcalTokenService, never()).findIcalToken(any());
            assertSingleInfoLog("ical_feed_token_rejected userId=null kind=LEAGUE reason=MALFORMED", ICAL_TOKEN);
        }

        @Test
        void rotatedIcalToken_readsAsAnonymous() {
            allow(false);
            when(userIcalTokenService.findIcalToken(USER_ID)).thenReturn(Optional.of("rotated-secret"));

            service.leagueFeed(leagueToken, "metro", "hoops");

            verifyReadAsAVisitor();
            assertSingleInfoLog("ical_feed_token_rejected userId=7 kind=LEAGUE reason=MAC_MISMATCH", leagueToken);
        }

        @Test
        void unknownUser_readsAsAnonymous() {
            allow(false);
            String unknownUser = codec.issue(8L, OwnerType.LEAGUE, LEAGUE_ID, ICAL_TOKEN);

            service.leagueFeed(unknownUser, "metro", "hoops");

            verifyReadAsAVisitor();
            assertSingleInfoLog("ical_feed_token_rejected userId=8 kind=LEAGUE reason=NO_ICAL_TOKEN", unknownUser);
        }

        @Test
        void denied_isEmpty_checkedAsTheTokenUser_onTheLeagueResource() {
            allow(false);

            assertThat(service.leagueFeed(leagueToken, "metro", "hoops")).isSameAs(IcalCalendar.empty());
            verify(gameService, never()).getGamesOfLeague(any(), any(), any(), any());
            verify(permissionContext)
                    .isAllowed(
                            argThat(p -> p.id().equals(USER_ID)),
                            argThat(r -> r.getKind().equals("league")
                                    && r.getAttributes()
                                            .get("leagueVisibility")
                                            .getAttributeValue()
                                            .toValue()
                                            .getStringValue()
                                            .equals("UNLISTED")),
                            eq(PlaygroundResourceAction.READ));
            assertSingleInfoLog("ical_feed_read_denied userId=7 kind=LEAGUE", leagueToken);
        }

        @Test
        void unknownOrMissingToken_checksAsAnonymous() {
            allow(false);

            service.leagueFeed("rotated-away", "metro", "hoops");
            service.leagueFeed(null, "metro", "hoops");

            verify(permissionContext, times(2)).isAllowed(isNull(), any(), eq(PlaygroundResourceAction.READ));
            assertSingleInfoLog("ical_feed_token_rejected userId=null kind=LEAGUE reason=MALFORMED", "rotated-away");
        }

        @Test
        void blankOrNullToken_checksAsAnonymousWithoutLoggingARejection() {
            allow(false);

            service.leagueFeed("", "metro", "hoops");
            service.leagueFeed("  ", "metro", "hoops");
            service.leagueFeed(null, "metro", "hoops");

            verify(permissionContext, times(3)).isAllowed(isNull(), any(), eq(PlaygroundResourceAction.READ));
            verify(userIcalTokenService, never()).findIcalToken(any());
            assertThat(logs.list).noneMatch(event -> event.getFormattedMessage().contains("ical_feed_token_rejected"));
        }

        @Test
        void allowed_mapsGamesToEvents() {
            allow(true);
            Game twoTeams = game(100L, NOW.plus(Duration.ofDays(1)), GameStatus.SCHEDULED);
            twoTeams.setSeasonId(5L);
            Game cancelled = game(101L, NOW.plus(Duration.ofDays(2)), GameStatus.CANCELLED);
            cancelled.setEndDate(cancelled.getStartDate().minus(Duration.ofMinutes(5)));
            Game forfeited = game(102L, NOW.plus(Duration.ofDays(3)), GameStatus.FORFEITED);
            forfeited.setEndDate(forfeited.getStartDate().plus(Duration.ofMinutes(45)));
            when(gamePlaces.placesOf(
                            eq(List.of(100L, 101L, 102L)),
                            argThat(reader -> reader.id().equals(USER_ID))))
                    .thenReturn(Map.of(
                            100L,
                            new PlaceDetails(
                                    null,
                                    "A park",
                                    new Address("12 Example Street", "Test City", "TX", "12345", "US"),
                                    null,
                                    "Court 3"),
                            102L,
                            new PlaceDetails(
                                    null, null, new Address(null, "Test City", null, "12345", "US"), null, null)));
            when(gameService.getGamesOfLeague(
                            eq(LEAGUE_ID),
                            eq(NOW.minus(Duration.ofDays(90))),
                            eq(NOW.plus(Duration.ofDays(90))),
                            argThat(reader -> reader.id().equals(USER_ID))))
                    .thenReturn(List.of(twoTeams, cancelled, forfeited));
            when(teamInstanceRepository.findByGame_IdInOrderBySideNumberAsc(anyCollection()))
                    .thenReturn(List.of(
                            team(2L, twoTeams, "Red"), team(3L, cancelled, "Solo"), team(1L, twoTeams, "Blue")));
            Season season = new Season();
            season.setId(5L);
            season.setName("Spring 2026");
            when(seasonRepository.findAllById(anyCollection())).thenReturn(List.of(season));

            IcalCalendar calendar = service.leagueFeed(leagueToken, "metro", "hoops");

            assertThat(calendar.name()).isEqualTo("Metro Hoops");
            assertThat(calendar.timezone()).isEqualTo("America/Chicago");
            assertThat(calendar.events())
                    .extracting(IcalEvent::summary)
                    .containsExactly(
                            "Red vs Blue — Basketball",
                            "Cancelled: Metro Hoops — Basketball",
                            "Forfeited: Metro Hoops — Basketball");
            IcalEvent first = calendar.events().getFirst();
            assertThat(first.uid()).isEqualTo("game-100@sports-playground.fyi");
            assertThat(first.end()).isEqualTo(first.start().plus(Duration.ofHours(2)));
            assertThat(first.location()).isEqualTo("A park, Court 3, 12 Example Street, Test City, TX 12345, US");
            assertThat(first.url()).isEqualTo(BASE + "/game/100");
            assertThat(first.description())
                    .isEqualTo("Metro Hoops · Spring 2026\n\nOpen in Playground: " + BASE + "/game/100");
            assertThat(first.cancelled()).isFalse();
            assertThat(calendar.events().get(1).end())
                    .isEqualTo(cancelled.getStartDate().plus(Duration.ofHours(2)));
            assertThat(calendar.events().get(1).location()).isNull();
            assertThat(calendar.events().get(1).description()).startsWith("Metro Hoops\n\n");
            assertThat(calendar.events().get(2).end()).isEqualTo(forfeited.getEndDate());
            assertThat(calendar.events().get(2).location()).isEqualTo("Test City, 12345, US");
            assertThat(calendar.events()).extracting(IcalEvent::cancelled).containsExactly(false, true, true);
        }

        @Test
        void endEqualToStart_getsDefaultDuration_andAnUnnamedTeamFallsBackToTheLeagueName() {
            allow(true);
            Game game = game(100L, NOW.plus(Duration.ofDays(1)), GameStatus.SCHEDULED);
            game.setEndDate(game.getStartDate());
            when(gameService.getGamesOfLeague(any(), any(), any(), any())).thenReturn(List.of(game));
            when(teamInstanceRepository.findByGame_IdInOrderBySideNumberAsc(anyCollection()))
                    .thenReturn(List.of(team(1L, game, "Red"), team(2L, game, null)));

            IcalEvent event =
                    service.leagueFeed(leagueToken, "metro", "hoops").events().getFirst();

            assertThat(event.end()).isEqualTo(game.getStartDate().plus(Duration.ofHours(2)));
            assertThat(event.summary()).isEqualTo("Metro Hoops — Basketball");
        }
    }

    @Nested
    class GroupFeed {

        private Group group;
        private GameSeries series;

        @BeforeEach
        void stubGroup() {
            group = new Group();
            group.setId(GROUP_ID);
            group.setSlug("tuesday-hoops");
            group.setName("Tuesday Hoops");
            group.setTimezone("America/New_York");
            when(groupRepository.findBySlug("tuesday-hoops")).thenReturn(Optional.of(group));
            series = new GameSeries();
            series.setId(SERIES_ID);
            series.setGroupId(GROUP_ID);
            series.setName("Tuesday Run");
            series.setDurationMinutes(90);
            series.setSportType(SportType.BASKETBALL);
            series.setPlace(new Place("Rec Center", null, null, "Court 1"));
        }

        @Test
        void unknownGroup_isEmpty() {
            assertThat(service.groupFeed(groupToken, "nope")).isSameAs(IcalCalendar.empty());
        }

        @Test
        void denied_isEmpty_onTheGroupResource() {
            allow(false);

            assertThat(service.groupFeed(groupToken, "tuesday-hoops")).isSameAs(IcalCalendar.empty());
            verify(permissionContext)
                    .isAllowed(
                            argThat(p -> p.id().equals(USER_ID)),
                            argThat(r -> r.getKind().equals("group")),
                            eq(PlaygroundResourceAction.READ));
            verify(gameSeriesService, never()).expandAllSeriesInWindow(any(), any(), any());
            assertSingleInfoLog("ical_feed_read_denied userId=7 kind=GROUP", groupToken);
        }

        @Test
        void allowed_mergesGamesAndVirtualOccurrences_sortedByStart() {
            allow(true);
            Game materialized = game(200L, NOW.plus(Duration.ofDays(4)), GameStatus.SCHEDULED);
            materialized.setSourceSeriesId(SERIES_ID);
            materialized.setSourceOccurrenceDate(LocalDate.of(2026, 5, 5));
            materialized.setEndDate(materialized.getStartDate().plus(Duration.ofMinutes(90)));
            Game adHoc = game(201L, NOW.minus(Duration.ofDays(1)), GameStatus.SCHEDULED);
            when(gameRepository.findByGroupIdAndStartDateBetweenOrderByStartDateAscIdAsc(
                            GROUP_ID, NOW.minus(Duration.ofDays(90)), NOW.plus(Duration.ofDays(90))))
                    .thenReturn(List.of(adHoc, materialized));
            when(gamePlaces.placesOf(
                            eq(List.of(201L, 200L)),
                            argThat(reader -> reader.id().equals(USER_ID))))
                    .thenReturn(Map.of(201L, new PlaceDetails(null, "A park", null, null, "Court 3")));
            when(venues.detailsOf(anyCollection()))
                    .thenReturn(Map.of(series.getPlace(), new PlaceDetails(null, "Rec Center", null, null, "Court 1")));
            when(gameSeriesRepository.findAllById(anyCollection())).thenReturn(List.of(series));
            Instant skippedStart = NOW.plus(Duration.ofDays(2));
            when(gameSeriesService.expandAllSeriesInWindow(GROUP_ID, NOW, NOW.plus(Duration.ofDays(90))))
                    .thenReturn(List.of(
                            new GameSeriesOccurrence(series, LocalDate.of(2026, 5, 3), skippedStart, true, null)));

            IcalCalendar calendar = service.groupFeed(groupToken, "tuesday-hoops");

            assertThat(calendar.name()).isEqualTo("Tuesday Hoops");
            assertThat(calendar.events())
                    .extracting(IcalEvent::uid)
                    .containsExactly(
                            "game-201@sports-playground.fyi",
                            "series-30-2026-05-03@sports-playground.fyi",
                            "series-30-2026-05-05@sports-playground.fyi");
            assertThat(calendar.events())
                    .extracting(IcalEvent::summary)
                    .containsExactly(
                            "Tuesday Hoops — Basketball",
                            "Cancelled: Tuesday Run — Basketball",
                            "Tuesday Run — Basketball");
            IcalEvent virtual = calendar.events().get(1);
            assertThat(virtual.cancelled()).isTrue();
            assertThat(virtual.end()).isEqualTo(skippedStart.plus(Duration.ofMinutes(90)));
            assertThat(virtual.url()).isEqualTo(BASE + "/group/tuesday-hoops");
            assertThat(virtual.location()).isEqualTo("Rec Center, Court 1");
            IcalEvent fromSeries = calendar.events().get(2);
            assertThat(fromSeries.url()).isEqualTo(BASE + "/game/200");
            assertThat(fromSeries.location()).isNull();
            assertThat(fromSeries.description())
                    .isEqualTo("Tuesday Hoops\n\nOpen in Playground: " + BASE + "/game/200");
            assertThat(calendar.events().getFirst().location()).isEqualTo("A park, Court 3");
        }
    }

    @Nested
    class Helpers {

        @Test
        void sportName_titleCases() {
            assertThat(IcalFeedServiceImpl.sportName(SportType.PICKLEBALL)).isEqualTo("Pickleball");
        }
    }
}
