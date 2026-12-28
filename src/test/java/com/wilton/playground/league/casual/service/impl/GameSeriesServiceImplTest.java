package com.wilton.playground.league.casual.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.service.geo.PlaceTimeZones;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.domain.sport.TennisFormat;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameCommands;
import com.wilton.playground.core.service.dto.sport.BasketballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.TennisGameMetadataRequest;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.GameSeriesStatus;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.domain.GroupStatus;
import com.wilton.playground.league.casual.domain.GroupVisibility;
import com.wilton.playground.league.casual.repository.GameSeriesRepository;
import com.wilton.playground.league.casual.repository.GroupMembershipRepository;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.casual.rrule.RecurrenceField;
import com.wilton.playground.league.casual.rrule.RruleValidator;
import com.wilton.playground.league.casual.rrule.SeriesOccurrenceCalculator;
import com.wilton.playground.league.casual.rrule.WeeklyRecurrence;
import com.wilton.playground.league.casual.rrule.WeeklyRruleExpander;
import com.wilton.playground.league.casual.service.OccurrenceRsvpService;
import com.wilton.playground.league.casual.service.StandingRsvpService;
import com.wilton.playground.league.casual.service.dto.CreateGameSeriesRequest;
import com.wilton.playground.league.casual.service.dto.GameSeriesOccurrence;
import com.wilton.playground.league.casual.service.dto.SeriesDate;
import com.wilton.playground.league.casual.service.dto.UpdateGameSeriesRequest;
import com.wilton.playground.league.exception.GameSeriesEndedException;
import com.wilton.playground.league.exception.GameSeriesNotFoundException;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.GroupNotFoundException;
import com.wilton.playground.league.exception.InsufficientGroupRoleException;
import com.wilton.playground.league.exception.OccurrenceAlreadyMaterializedException;
import com.wilton.playground.league.exception.RRuleInvalidException;
import com.wilton.playground.league.exception.RecurrenceInvalidException;
import com.wilton.playground.league.exception.StaleWriteException;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import com.wilton.playground.league.shared.security.ResourceKinds;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.ArgumentValue;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class GameSeriesServiceImplTest {

    private static final Long CALLER_ID = 7L;
    private static final Long GROUP_ID = 99L;
    private static final Long SERIES_ID = 300L;
    private static final LocalDateTime DTSTART = LocalDateTime.parse("2026-04-21T19:00");

    private static final GameMetadataRequest BASKETBALL_DEFAULTS =
            new BasketballGameMetadataRequest(BasketballFormat.FIVE_ON_FIVE, 4);

    @Mock
    private GameSeriesRepository gameSeriesRepository;

    @Mock
    private GroupRepository groupRepository;

    @Mock
    private LeaguePermissionContext permissionContext;

    @Mock
    private GameRepository gameRepository;

    @Mock
    private GameCommands gameCommands;

    @Mock
    private GroupMembershipRepository membershipRepository;

    @Mock
    private OccurrenceRsvpService occurrenceRsvpService;

    @Mock
    private StandingRsvpService standingRsvpService;

    @Mock
    private OwnerArchiveGate ownerArchiveGate;

    @Mock
    private PlaceTimeZones placeTimeZones;

    private GameSeriesServiceImpl service;
    private Group group;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        RruleValidator rruleValidator = new RruleValidator();
        service = new GameSeriesServiceImpl(
                gameSeriesRepository,
                groupRepository,
                permissionContext,
                new SeriesAccess(gameSeriesRepository, permissionContext, membershipRepository, ownerArchiveGate),
                new SeriesTimeZones(groupRepository, placeTimeZones),
                rruleValidator,
                new SeriesOccurrenceCalculator(rruleValidator, new WeeklyRruleExpander()),
                gameRepository,
                gameCommands,
                occurrenceRsvpService,
                standingRsvpService,
                ownerArchiveGate);
        group = group();
        when(groupRepository.findById(GROUP_ID)).thenReturn(Optional.of(group));
        when(gameSeriesRepository.save(any(GameSeries.class))).thenAnswer(inv -> {
            GameSeries s = inv.getArgument(0);
            if (s.getId() == null) {
                s.setId(SERIES_ID);
            }
            return s;
        });
        allowAll();
    }

    private void allowAll() {
        when(permissionContext.isAllowed(any(), any(), any())).thenReturn(true);
    }

    private void callerIsPlainMember() {
        when(permissionContext.isAllowed(any(), any(), any())).thenReturn(false);
        when(permissionContext.isAllowed(any(), any(), eq(PlaygroundResourceAction.READ)))
                .thenReturn(true);
    }

    private void callerIsNonMember() {
        when(permissionContext.isAllowed(any(), any(), any())).thenReturn(false);
    }

    private static Group group() {
        Group group = new Group();
        group.setId(GROUP_ID);
        group.setSlug("tuesday-hoops");
        group.setName("Tuesday Hoops");
        group.setVisibility(GroupVisibility.UNLISTED);
        group.setStatus(GroupStatus.ACTIVE);
        group.setTimezone("America/New_York");
        group.setCreatedByUserId(CALLER_ID);
        return group;
    }

    private static GameSeries series() {
        GameSeries series = new GameSeries();
        series.setId(SERIES_ID);
        series.setGroupId(GROUP_ID);
        series.setName("Tuesday Run");
        series.setRrule("FREQ=WEEKLY;BYDAY=TU");
        series.setDtstart(DTSTART);
        series.setDurationMinutes(90);
        series.setSportType(SportType.BASKETBALL);
        series.setGameDefaults(BASKETBALL_DEFAULTS);
        series.setStatus(GameSeriesStatus.ACTIVE);
        series.setVersion(3L);
        return series;
    }

    private void stubSeries(GameSeries series) {
        when(gameSeriesRepository.findById(SERIES_ID)).thenReturn(Optional.of(series));
        when(gameSeriesRepository.findGroupIdById(SERIES_ID)).thenReturn(Optional.of(series.getGroupId()));
        when(gameSeriesRepository.findByIdForUpdate(SERIES_ID)).thenReturn(Optional.of(series));
    }

    private static PlaygroundPrincipal principal() {
        return new PlaygroundPrincipal(
                CALLER_ID,
                "user7",
                "u7@example.com",
                "First",
                "Last",
                "User 7",
                Set.of(new SimpleGrantedAuthority("ROLE_USER")),
                Locale.US,
                new ConcurrentHashMap<>());
    }

    private static final Place REC_CENTER = new Place("Rec Center", null, null, "Court 1");

    private static final WeeklyRecurrence WEEKLY = new WeeklyRecurrence(1, Set.of(), null, null);

    private static CreateGameSeriesRequest createRequest(WeeklyRecurrence recurrence) {
        return new CreateGameSeriesRequest(
                GROUP_ID, "Tuesday Run", recurrence, DTSTART, 90, REC_CENTER, BASKETBALL_DEFAULTS, 12);
    }

    private static CreateGameSeriesRequest validCreateRequest() {
        return createRequest(new WeeklyRecurrence(1, Set.of(DayOfWeek.TUESDAY), null, null));
    }

    private static UpdateGameSeriesRequest defaultsUpdate(GameMetadataRequest defaults) {
        return new UpdateGameSeriesRequest(
                SERIES_ID,
                null,
                null,
                ArgumentValue.omitted(),
                null,
                null,
                ArgumentValue.omitted(),
                ArgumentValue.omitted(),
                defaults,
                null);
    }

    private static UpdateGameSeriesRequest updateRequest(Long expectedVersion) {
        return new UpdateGameSeriesRequest(
                SERIES_ID,
                expectedVersion,
                "Renamed",
                ArgumentValue.omitted(),
                null,
                null,
                ArgumentValue.omitted(),
                ArgumentValue.omitted(),
                null,
                null);
    }

    private void groupIsArchived() {
        doThrow(new GroupArchivedException(GROUP_ID))
                .when(ownerArchiveGate)
                .requireNotArchived(OwnerType.GROUP, GROUP_ID);
    }

    private static UpdateGameSeriesRequest placeUpdate(Place place, String court, Integer maxParticipants) {
        return new UpdateGameSeriesRequest(
                SERIES_ID,
                null,
                null,
                ArgumentValue.omitted(),
                null,
                null,
                ArgumentValue.ofNullable(place),
                ArgumentValue.ofNullable(court),
                null,
                maxParticipants);
    }

    private static UpdateGameSeriesRequest capUpdate(int maxParticipants) {
        return new UpdateGameSeriesRequest(
                SERIES_ID,
                null,
                null,
                ArgumentValue.omitted(),
                null,
                null,
                ArgumentValue.omitted(),
                ArgumentValue.omitted(),
                null,
                maxParticipants);
    }

    private static UpdateGameSeriesRequest recurrenceUpdate(
            ArgumentValue<WeeklyRecurrence> recurrence, LocalDateTime dtstart) {
        return new UpdateGameSeriesRequest(
                SERIES_ID,
                null,
                null,
                recurrence,
                dtstart,
                null,
                ArgumentValue.omitted(),
                ArgumentValue.omitted(),
                null,
                null);
    }

    @Nested
    class CreateGameSeries {

        @Test
        void happyPath_savesActiveSeriesWithEmptySkipDates() {
            GameSeries result = service.createGameSeries(validCreateRequest(), principal());

            assertThat(result.getId()).isEqualTo(SERIES_ID);
            assertThat(result.getGroupId()).isEqualTo(GROUP_ID);
            assertThat(result.getRrule()).isEqualTo("FREQ=WEEKLY;INTERVAL=1;BYDAY=TU");
            assertThat(result.getDtstart()).isEqualTo(DTSTART);
            assertThat(result.getDurationMinutes()).isEqualTo(90);
            assertThat(result.getPlace()).isEqualTo(REC_CENTER);
            assertThat(result.getSportType()).isEqualTo(SportType.BASKETBALL);
            assertThat(result.getGameDefaults()).isEqualTo(BASKETBALL_DEFAULTS);
            assertThat(result.getMaxParticipants()).isEqualTo(12);
            assertThat(result.getStatus()).isEqualTo(GameSeriesStatus.ACTIVE);
            assertThat(result.getSkipDates()).isEmpty();
        }

        @Test
        void authorizesCreateOnGameSeriesResourceCarryingGroupId() {
            service.createGameSeries(validCreateRequest(), principal());

            ArgumentCaptor<PermissionResource> resource = ArgumentCaptor.forClass(PermissionResource.class);
            verify(permissionContext).isAllowed(any(), resource.capture(), eq(PlaygroundResourceAction.CREATE));
            assertThat(resource.getValue().getKind()).isEqualTo(ResourceKinds.GAME_SERIES);
            assertThat(resource.getValue()
                            .getAttributes()
                            .get("groupId")
                            .getAttributeValue()
                            .toValue()
                            .getStringValue())
                    .isEqualTo(GROUP_ID.toString());
        }

        @Test
        void missingGroup_throwsGroupNotFound() {
            when(groupRepository.findById(GROUP_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.createGameSeries(validCreateRequest(), principal()))
                    .isInstanceOf(GroupNotFoundException.class);
            verify(gameSeriesRepository, never()).save(any());
        }

        @Test
        void nonMember_throwsGroupNotFound_noEnumeration() {
            callerIsNonMember();

            assertThatThrownBy(() -> service.createGameSeries(validCreateRequest(), principal()))
                    .isInstanceOf(GroupNotFoundException.class);
            verify(gameSeriesRepository, never()).save(any());
        }

        @Test
        void memberWithoutAdmin_throwsInsufficientGroupRole() {
            callerIsPlainMember();

            assertThatThrownBy(() -> service.createGameSeries(validCreateRequest(), principal()))
                    .isInstanceOf(InsufficientGroupRoleException.class);
            verify(gameSeriesRepository, never()).save(any());
        }

        @Test
        void createGameSeries_decidesUnderTheGroupLock() {
            doThrow(new GroupArchivedException(GROUP_ID))
                    .when(ownerArchiveGate)
                    .requireNotArchived(OwnerType.GROUP, GROUP_ID);

            assertThatThrownBy(() -> service.createGameSeries(validCreateRequest(), principal()))
                    .isInstanceOf(GroupArchivedException.class);
            verify(gameSeriesRepository, never()).save(any());

            reset(ownerArchiveGate);
            group.setStatus(GroupStatus.ARCHIVED);

            assertThat(service.createGameSeries(validCreateRequest(), principal())
                            .getId())
                    .isEqualTo(SERIES_ID);
            verify(ownerArchiveGate).requireNotArchived(OwnerType.GROUP, GROUP_ID);
            verify(gameSeriesRepository).save(any());
        }

        @Test
        void archivedGroup_nonMemberStillSeesNotFound_authRunsFirst() {
            doThrow(new GroupArchivedException(GROUP_ID))
                    .when(ownerArchiveGate)
                    .requireNotArchived(OwnerType.GROUP, GROUP_ID);
            callerIsNonMember();

            assertThatThrownBy(() -> service.createGameSeries(validCreateRequest(), principal()))
                    .isInstanceOf(GroupNotFoundException.class);
            verifyNoInteractions(ownerArchiveGate);
        }

        @Test
        void invalidRecurrence_throwsRecurrenceInvalid() {
            assertThatThrownBy(() -> service.createGameSeries(
                            createRequest(new WeeklyRecurrence(3, Set.of(), null, null)), principal()))
                    .isInstanceOf(RecurrenceInvalidException.class)
                    .extracting("field")
                    .isEqualTo(RecurrenceField.INTERVAL_WEEKS);
            verify(gameSeriesRepository, never()).save(any());
        }

        @Test
        void untilDateExactlyFiveYearsAfterDtstart_isStoredAsTheEndOfThatDay() {
            GameSeries result = service.createGameSeries(
                    createRequest(new WeeklyRecurrence(1, Set.of(), LocalDate.of(2031, 4, 21), null)), principal());

            assertThat(result.getRrule()).isEqualTo("FREQ=WEEKLY;INTERVAL=1;UNTIL=20310421T235959");
        }

        @Test
        void nonPositiveDuration_throwsIllegalArgument() {
            CreateGameSeriesRequest request =
                    new CreateGameSeriesRequest(GROUP_ID, null, WEEKLY, DTSTART, 0, null, BASKETBALL_DEFAULTS, null);

            assertThatThrownBy(() -> service.createGameSeries(request, principal()))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        void nonPositiveMaxParticipants_throwsIllegalArgument() {
            CreateGameSeriesRequest request =
                    new CreateGameSeriesRequest(GROUP_ID, null, WEEKLY, DTSTART, 60, null, BASKETBALL_DEFAULTS, 0);

            assertThatThrownBy(() -> service.createGameSeries(request, principal()))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    class UpdateGameSeries {

        @Test
        void happyPath_appliesNonNullFieldsOnly() {
            GameSeries existing = series();
            stubSeries(existing);

            GameSeries result = service.updateGameSeries(updateRequest(3L), principal());

            assertThat(result.getName()).isEqualTo("Renamed");
            assertThat(result.getRrule()).isEqualTo("FREQ=WEEKLY;BYDAY=TU");
            assertThat(result.getDurationMinutes()).isEqualTo(90);
            assertThat(result.getGameDefaults()).isEqualTo(BASKETBALL_DEFAULTS);
        }

        @Test
        void missingSeries_throwsNotFound() {
            when(gameSeriesRepository.findGroupIdById(SERIES_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.updateGameSeries(updateRequest(null), principal()))
                    .isInstanceOf(GameSeriesNotFoundException.class);
        }

        @Test
        void nonMember_throwsGameSeriesNotFound() {
            stubSeries(series());
            callerIsNonMember();

            assertThatThrownBy(() -> service.updateGameSeries(updateRequest(null), principal()))
                    .isInstanceOf(GameSeriesNotFoundException.class);
            verify(gameSeriesRepository, never()).save(any());
            verify(gameSeriesRepository, never()).findByIdForUpdate(any());
        }

        @Test
        void authorizesOnAScalarRead_thenLocksTheSeriesRow() {
            stubSeries(series());

            service.updateGameSeries(updateRequest(null), principal());

            InOrder order = inOrder(gameSeriesRepository, permissionContext);
            order.verify(gameSeriesRepository).findGroupIdById(SERIES_ID);
            order.verify(permissionContext).isAllowed(any(), any(), eq(PlaygroundResourceAction.UPDATE));
            order.verify(gameSeriesRepository).findByIdForUpdate(SERIES_ID);
            verify(gameSeriesRepository, never()).findById(any());
        }

        @Test
        void memberWithoutAdmin_throwsInsufficientGroupRole() {
            stubSeries(series());
            callerIsPlainMember();

            assertThatThrownBy(() -> service.updateGameSeries(updateRequest(null), principal()))
                    .isInstanceOf(InsufficientGroupRoleException.class);
            verify(gameSeriesRepository, never()).save(any());
        }

        @Test
        void staleExpectedVersion_throwsStaleWrite() {
            stubSeries(series());

            assertThatThrownBy(() -> service.updateGameSeries(updateRequest(2L), principal()))
                    .isInstanceOf(StaleWriteException.class);
            verify(gameSeriesRepository, never()).save(any());
        }

        @Test
        void optimisticLockFailureOnSave_mapsToStaleWrite() {
            stubSeries(series());
            when(gameSeriesRepository.save(any(GameSeries.class)))
                    .thenThrow(new ObjectOptimisticLockingFailureException(GameSeries.class, SERIES_ID));

            assertThatThrownBy(() -> service.updateGameSeries(updateRequest(null), principal()))
                    .isInstanceOf(StaleWriteException.class);
        }

        @Test
        void endedSeries_throwsGameSeriesEnded() {
            GameSeries ended = series();
            ended.setStatus(GameSeriesStatus.ENDED);
            stubSeries(ended);

            assertThatThrownBy(() -> service.updateGameSeries(updateRequest(null), principal()))
                    .isInstanceOf(GameSeriesEndedException.class);
        }

        @Test
        void archivedGroup_throwsGroupArchived() {
            stubSeries(series());
            groupIsArchived();

            assertThatThrownBy(() -> service.updateGameSeries(updateRequest(null), principal()))
                    .isInstanceOf(GroupArchivedException.class);
            verify(gameSeriesRepository, never()).findByIdForUpdate(any());
        }

        @Test
        void aPlaceInAnotherZone_movesItsGames_afterTheSave_andBeforeAnswersArePromoted() {
            GameSeries existing = series();
            existing.setPlace(REC_CENTER);
            existing.setMaxParticipants(4);
            stubSeries(existing);
            Place beachHall = new Place("Beach Hall", null, null, null);
            when(placeTimeZones.zoneOf(any())).thenReturn(Optional.of("Europe/Paris"));

            service.updateGameSeries(placeUpdate(beachHall, "Court 4", 6), principal());

            InOrder order = inOrder(gameSeriesRepository, gameCommands, occurrenceRsvpService);
            order.verify(gameSeriesRepository).save(existing);
            order.verify(gameCommands)
                    .moveWithSeries(SERIES_ID, REC_CENTER, beachHall.withCourt("Court 4"), "Europe/Paris", CALLER_ID);
            order.verify(occurrenceRsvpService).promoteUpToCapForFutureOccurrences(existing);
        }

        @Test
        void aPlaceInTheSameZone_leavesItsGamesTheirZone() {
            GameSeries existing = series();
            existing.setTimeZone("Europe/Paris");
            stubSeries(existing);
            when(placeTimeZones.zoneOf(any())).thenReturn(Optional.of("Europe/Paris"));

            service.updateGameSeries(placeUpdate(REC_CENTER, null, null), principal());

            verify(gameCommands).moveWithSeries(SERIES_ID, null, REC_CENTER.withCourt(null), null, CALLER_ID);
        }

        @Test
        void raisedCap_drainsFutureWaitlists_afterTheSave() {
            GameSeries existing = series();
            existing.setMaxParticipants(4);
            stubSeries(existing);

            service.updateGameSeries(capUpdate(6), principal());

            InOrder order = inOrder(gameSeriesRepository, occurrenceRsvpService);
            order.verify(gameSeriesRepository).save(existing);
            order.verify(occurrenceRsvpService).promoteUpToCapForFutureOccurrences(existing);
        }

        @Test
        void loweredOrUnchangedCap_doesNotPromote() {
            GameSeries existing = series();
            existing.setMaxParticipants(4);
            stubSeries(existing);

            service.updateGameSeries(capUpdate(3), principal());
            service.updateGameSeries(updateRequest(null), principal());

            verify(occurrenceRsvpService, never()).promoteUpToCapForFutureOccurrences(any());
        }

        @Test
        void suppliedRecurrence_isValidatedOnUntilDate_andReplacesTheRule() {
            GameSeries existing = series();
            stubSeries(existing);

            assertThatThrownBy(() -> service.updateGameSeries(
                            recurrenceUpdate(
                                    ArgumentValue.ofNullable(
                                            new WeeklyRecurrence(1, Set.of(), LocalDate.of(2026, 4, 20), null)),
                                    null),
                            principal()))
                    .isInstanceOf(RecurrenceInvalidException.class)
                    .extracting("field", "code")
                    .containsExactly(RecurrenceField.UNTIL_DATE, RecurrenceInvalidException.BEFORE_DTSTART);

            GameSeries result = service.updateGameSeries(
                    recurrenceUpdate(ArgumentValue.ofNullable(new WeeklyRecurrence(2, Set.of(), null, 4)), null),
                    principal());
            assertThat(result.getRrule()).isEqualTo("FREQ=WEEKLY;INTERVAL=2;COUNT=4");
        }

        @Test
        void nullRecurrence_throwsRequired_afterLifecycleChecks_withoutWriting() {
            stubSeries(series());

            assertThatThrownBy(() -> service.updateGameSeries(
                            recurrenceUpdate(ArgumentValue.ofNullable(null), null), principal()))
                    .isInstanceOf(RecurrenceInvalidException.class)
                    .extracting("field", "code")
                    .containsExactly(RecurrenceField.INTERVAL_WEEKS, RecurrenceInvalidException.REQUIRED);
            verify(gameSeriesRepository, never()).save(any());

            GameSeries ended = series();
            ended.setStatus(GameSeriesStatus.ENDED);
            stubSeries(ended);
            assertThatThrownBy(() -> service.updateGameSeries(
                            recurrenceUpdate(ArgumentValue.ofNullable(null), null), principal()))
                    .isInstanceOf(GameSeriesEndedException.class);
        }

        @Test
        void changedDtstart_revalidatesStoredRuleAgainstNewAnchor_onDtstart() {
            GameSeries existing = series();
            existing.setRrule("FREQ=WEEKLY;UNTIL=20291231T235959");
            stubSeries(existing);

            assertThatThrownBy(() -> service.updateGameSeries(
                            recurrenceUpdate(ArgumentValue.omitted(), LocalDateTime.parse("2020-01-07T18:00")),
                            principal()))
                    .isInstanceOf(RecurrenceInvalidException.class)
                    .extracting("field", "code")
                    .containsExactly(RecurrenceField.DTSTART, RecurrenceInvalidException.TOO_FAR);
        }

        @Test
        void changedDtstart_storedRuleOnFiveYearBoundary_isAccepted() {
            GameSeries existing = series();
            existing.setRrule("FREQ=WEEKLY;INTERVAL=1;UNTIL=20310421T235959");
            stubSeries(existing);
            LocalDateTime laterSameDay = LocalDateTime.parse("2026-04-21T21:00");

            GameSeries result =
                    service.updateGameSeries(recurrenceUpdate(ArgumentValue.omitted(), laterSameDay), principal());

            assertThat(result.getDtstart()).isEqualTo(laterSameDay);
            assertThat(result.getRrule()).isEqualTo("FREQ=WEEKLY;INTERVAL=1;UNTIL=20310421T235959");
        }

        @Test
        void defaultsOfTheSeriesSport_replaceTheOldOnes() {
            stubSeries(series());
            GameMetadataRequest defaults = new BasketballGameMetadataRequest(BasketballFormat.THREE_ON_THREE, null);

            GameSeries result = service.updateGameSeries(defaultsUpdate(defaults), principal());

            assertThat(result.getGameDefaults()).isEqualTo(defaults);
        }

        @Test
        void defaultsOfAnotherSport_areRefused() {
            GameSeries existing = series();
            stubSeries(existing);

            assertThatThrownBy(() -> service.updateGameSeries(
                            defaultsUpdate(new TennisGameMetadataRequest(TennisFormat.SINGLES, 3, true)), principal()))
                    .isInstanceOf(InvalidRequestException.class);
            assertThat(existing.getGameDefaults()).isEqualTo(BASKETBALL_DEFAULTS);
            verify(gameSeriesRepository, never()).save(any());
        }
    }

    @Nested
    class EndGameSeries {

        @Test
        void happyPath_setsEnded() {
            stubSeries(series());

            GameSeries result = service.endGameSeries(SERIES_ID, principal());

            assertThat(result.getStatus()).isEqualTo(GameSeriesStatus.ENDED);
            verify(gameSeriesRepository).save(result);
        }

        @Test
        void locksTheGroupAndThenTheSeries_andLoadsTheSeriesOnlyWithTheLock() {
            stubSeries(series());

            service.endGameSeries(SERIES_ID, principal());

            InOrder order = inOrder(gameSeriesRepository, permissionContext, ownerArchiveGate);
            order.verify(permissionContext).isAllowed(any(), any(), eq(PlaygroundResourceAction.END));
            order.verify(ownerArchiveGate).lockArchived(OwnerType.GROUP, GROUP_ID);
            order.verify(gameSeriesRepository).findByIdForUpdate(SERIES_ID);
            verify(gameSeriesRepository, never()).findById(any());
        }

        @Test
        void alreadyEnded_alsoByAnArchiveOfTheGroup_isIdempotentNoWrite() {
            GameSeries ended = series();
            ended.setStatus(GameSeriesStatus.ENDED);
            stubSeries(ended);
            when(ownerArchiveGate.lockArchived(OwnerType.GROUP, GROUP_ID)).thenReturn(true);
            groupIsArchived();

            GameSeries result = service.endGameSeries(SERIES_ID, principal());

            assertThat(result.getStatus()).isEqualTo(GameSeriesStatus.ENDED);
            verify(gameSeriesRepository, never()).save(any());
        }

        @Test
        void nonMember_throwsGameSeriesNotFound() {
            stubSeries(series());
            callerIsNonMember();

            assertThatThrownBy(() -> service.endGameSeries(SERIES_ID, principal()))
                    .isInstanceOf(GameSeriesNotFoundException.class);
        }

        @Test
        void memberWithoutAdmin_throwsInsufficientGroupRole() {
            stubSeries(series());
            callerIsPlainMember();

            assertThatThrownBy(() -> service.endGameSeries(SERIES_ID, principal()))
                    .isInstanceOf(InsufficientGroupRoleException.class);
        }
    }

    @Nested
    class UpcomingOccurrences {

        @Test
        void returnsOccurrencesWithStartInstantSkipFlagAndMaterializedGame() {
            GameSeries existing = series();
            existing.setSkipDates(new LocalDate[] {LocalDate.of(2026, 4, 28)});
            stubSeries(existing);
            Game materialized = new Game();
            materialized.setId(900L);
            materialized.setSourceOccurrenceDate(LocalDate.of(2026, 5, 5));
            when(gameRepository.findBySourceSeriesIdAndSourceOccurrenceDateIn(eq(SERIES_ID), any()))
                    .thenReturn(List.of(materialized));

            List<GameSeriesOccurrence> result = service.upcomingOccurrences(
                    SERIES_ID, LocalDate.of(2026, 4, 21), LocalDate.of(2026, 5, 5), principal());

            assertThat(result)
                    .extracting(GameSeriesOccurrence::localOccurrenceDate)
                    .containsExactly(LocalDate.of(2026, 4, 21), LocalDate.of(2026, 4, 28), LocalDate.of(2026, 5, 5));
            assertThat(result).extracting(GameSeriesOccurrence::skipped).containsExactly(false, true, false);
            assertThat(result.get(2).materializedGame()).isSameAs(materialized);
            assertThat(result.get(0).materializedGame()).isNull();
            assertThat(result.get(0).startInstant()).isEqualTo(Instant.parse("2026-04-21T23:00:00Z"));
            assertThat(result.get(0).series()).isSameAs(existing);
        }

        @Test
        void materializedOccurrence_reportsTheGamesOwnStart_notTheCurrentRule() {
            stubSeries(series());
            Game materialized = new Game();
            materialized.setId(900L);
            materialized.setSourceOccurrenceDate(LocalDate.of(2026, 5, 5));
            materialized.setStartDate(Instant.parse("2026-05-05T22:00:00Z"));
            when(gameRepository.findBySourceSeriesIdAndSourceOccurrenceDateIn(eq(SERIES_ID), any()))
                    .thenReturn(List.of(materialized));

            List<GameSeriesOccurrence> result = service.upcomingOccurrences(
                    SERIES_ID, LocalDate.of(2026, 5, 5), LocalDate.of(2026, 5, 5), principal());

            assertThat(result.getFirst().startInstant()).isEqualTo(Instant.parse("2026-05-05T22:00:00Z"));
        }

        @Test
        void fromAfterTo_throwsIllegalArgument() {
            stubSeries(series());

            assertThatThrownBy(() -> service.upcomingOccurrences(
                            SERIES_ID, LocalDate.of(2026, 5, 5), LocalDate.of(2026, 4, 21), principal()))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        void nonMember_throwsNotFound() {
            stubSeries(series());
            callerIsNonMember();

            assertThatThrownBy(() -> service.upcomingOccurrences(
                            SERIES_ID, LocalDate.of(2026, 4, 21), LocalDate.of(2026, 5, 5), principal()))
                    .isInstanceOf(GameSeriesNotFoundException.class);
        }

        @Test
        void longWindow_isTruncatedToTheFirstHundred() {
            stubSeries(series());
            when(gameRepository.findBySourceSeriesIdAndSourceOccurrenceDateIn(eq(SERIES_ID), any()))
                    .thenReturn(List.of());

            List<GameSeriesOccurrence> result = service.upcomingOccurrences(
                    SERIES_ID, LocalDate.of(2026, 4, 21), LocalDate.of(2030, 4, 21), principal());

            assertThat(result).hasSize(100);
            assertThat(result.getFirst().localOccurrenceDate()).isEqualTo(LocalDate.of(2026, 4, 21));
        }
    }

    @Nested
    class FindOccurrences {

        @Test
        void resolvesRuleOccurrencesAndMaterializedGames_dropsNonOccurrences() {
            GameSeries existing = series();
            existing.setSkipDates(new LocalDate[] {LocalDate.of(2026, 4, 28)});
            when(gameSeriesRepository.findAllById(any())).thenReturn(List.of(existing));
            Game materialized = new Game();
            materialized.setId(900L);
            materialized.setSourceOccurrenceDate(LocalDate.of(2026, 5, 5));
            materialized.setStartDate(Instant.parse("2026-05-07T22:00:00Z"));
            when(gameRepository.findBySourceSeriesIdAndSourceOccurrenceDateIn(eq(SERIES_ID), any()))
                    .thenReturn(List.of(materialized));
            SeriesDate ruleDate = new SeriesDate(SERIES_ID, LocalDate.of(2026, 4, 21));
            SeriesDate skippedDate = new SeriesDate(SERIES_ID, LocalDate.of(2026, 4, 28));
            SeriesDate materializedDate = new SeriesDate(SERIES_ID, LocalDate.of(2026, 5, 5));
            SeriesDate wednesday = new SeriesDate(SERIES_ID, LocalDate.of(2026, 4, 22));

            Map<SeriesDate, GameSeriesOccurrence> result =
                    service.findOccurrences(Set.of(ruleDate, skippedDate, materializedDate, wednesday), principal());

            assertThat(result).containsOnlyKeys(ruleDate, skippedDate, materializedDate);
            assertThat(result.get(ruleDate).startInstant()).isEqualTo(Instant.parse("2026-04-21T23:00:00Z"));
            assertThat(result.get(skippedDate).skipped()).isTrue();
            assertThat(result.get(materializedDate).materializedGame()).isSameAs(materialized);
            assertThat(result.get(materializedDate).startInstant()).isEqualTo(Instant.parse("2026-05-07T22:00:00Z"));
        }

        @Test
        void materializedDateNoLongerOnTheRule_isStillResolved() {
            GameSeries existing = series();
            existing.setRrule("FREQ=WEEKLY;BYDAY=WE");
            when(gameSeriesRepository.findAllById(any())).thenReturn(List.of(existing));
            Game materialized = new Game();
            materialized.setId(900L);
            materialized.setSourceOccurrenceDate(LocalDate.of(2026, 5, 5));
            materialized.setStartDate(Instant.parse("2026-05-05T23:00:00Z"));
            when(gameRepository.findBySourceSeriesIdAndSourceOccurrenceDateIn(eq(SERIES_ID), any()))
                    .thenReturn(List.of(materialized));
            SeriesDate key = new SeriesDate(SERIES_ID, LocalDate.of(2026, 5, 5));

            assertThat(service.findOccurrences(Set.of(key), principal())).containsOnlyKeys(key);
        }

        @Test
        void nonMember_getsNothing() {
            callerIsNonMember();
            when(gameSeriesRepository.findAllById(any())).thenReturn(List.of(series()));

            assertThat(service.findOccurrences(
                            Set.of(new SeriesDate(SERIES_ID, LocalDate.of(2026, 4, 21))), principal()))
                    .isEmpty();
            verify(gameRepository, never()).findBySourceSeriesIdAndSourceOccurrenceDateIn(any(), any());
        }

        @Test
        void emptyInput_returnsEmpty() {
            assertThat(service.findOccurrences(Set.of(), principal())).isEmpty();
            verify(gameSeriesRepository, never()).findAllById(any());
        }
    }

    @Nested
    class ExpandAllSeriesInWindow {

        @Test
        void keepsVirtualAndSkippedDates_dropsMaterializedOnes() {
            GameSeries existing = series();
            existing.setSkipDates(new LocalDate[] {LocalDate.of(2026, 4, 28)});
            when(gameSeriesRepository.findByGroupIdAndStatus(GROUP_ID, GameSeriesStatus.ACTIVE))
                    .thenReturn(List.of(existing));
            Game materialized = new Game();
            materialized.setSourceOccurrenceDate(LocalDate.of(2026, 5, 5));
            materialized.setStartDate(Instant.parse("2026-06-30T23:00:00Z"));
            when(gameRepository.findBySourceSeriesIdAndSourceOccurrenceDateIn(eq(SERIES_ID), any()))
                    .thenReturn(List.of(materialized));

            List<GameSeriesOccurrence> result = service.expandAllSeriesInWindow(
                    GROUP_ID, Instant.parse("2026-04-22T00:00:00Z"), Instant.parse("2026-05-12T23:00:00Z"));

            assertThat(result)
                    .extracting(GameSeriesOccurrence::localOccurrenceDate)
                    .containsExactly(LocalDate.of(2026, 4, 21), LocalDate.of(2026, 4, 28), LocalDate.of(2026, 5, 12));
            assertThat(result).extracting(GameSeriesOccurrence::skipped).containsExactly(false, true, false);
            assertThat(result)
                    .extracting(GameSeriesOccurrence::materializedGame)
                    .containsOnlyNulls();
            assertThat(result.getFirst().startInstant()).isEqualTo(Instant.parse("2026-04-21T23:00:00Z"));
        }

        @Test
        void occurrenceEndingExactlyAtFrom_isExcluded() {
            when(gameSeriesRepository.findByGroupIdAndStatus(GROUP_ID, GameSeriesStatus.ACTIVE))
                    .thenReturn(List.of(series()));

            List<GameSeriesOccurrence> result = service.expandAllSeriesInWindow(
                    GROUP_ID, Instant.parse("2026-04-22T00:30:00Z"), Instant.parse("2026-04-29T00:00:00Z"));

            assertThat(result)
                    .extracting(GameSeriesOccurrence::localOccurrenceDate)
                    .containsExactly(LocalDate.of(2026, 4, 28));
        }

        @Test
        @ExtendWith(OutputCaptureExtension.class)
        void seriesThatFailsToExpand_isOmitted_andLoggedWithoutItsMessage(CapturedOutput output) {
            GameSeries broken = series();
            broken.setId(301L);
            broken.setRrule("FREQ=BOGUS");
            when(gameSeriesRepository.findByGroupIdAndStatus(GROUP_ID, GameSeriesStatus.ACTIVE))
                    .thenReturn(List.of(broken, series()));

            List<GameSeriesOccurrence> result = service.expandAllSeriesInWindow(
                    GROUP_ID, Instant.parse("2026-04-21T00:00:00Z"), Instant.parse("2026-04-22T00:00:00Z"));

            assertThat(result).extracting(o -> o.series().getId()).containsExactly(SERIES_ID);
            assertThat(output.getAll())
                    .contains("Series 301 ")
                    .contains(RRuleInvalidException.class.getName() + "\n\tat ")
                    .doesNotContain("FREQ=BOGUS");
        }

        @Test
        void occurrenceRunningPastLocalMidnight_isKeptWhenFromFallsOnTheNextDate() {
            GameSeries late = series();
            late.setDtstart(LocalDateTime.parse("2026-04-21T23:00"));
            when(gameSeriesRepository.findByGroupIdAndStatus(GROUP_ID, GameSeriesStatus.ACTIVE))
                    .thenReturn(List.of(late));

            List<GameSeriesOccurrence> result = service.expandAllSeriesInWindow(
                    GROUP_ID, Instant.parse("2026-04-22T04:15:00Z"), Instant.parse("2026-04-23T00:00:00Z"));

            assertThat(result)
                    .extracting(GameSeriesOccurrence::localOccurrenceDate)
                    .containsExactly(LocalDate.of(2026, 4, 21));
        }

        @Test
        void occurrenceStartingAfterTo_onTheSameLocalDate_isExcluded() {
            when(gameSeriesRepository.findByGroupIdAndStatus(GROUP_ID, GameSeriesStatus.ACTIVE))
                    .thenReturn(List.of(series()));

            List<GameSeriesOccurrence> result = service.expandAllSeriesInWindow(
                    GROUP_ID, Instant.parse("2026-04-21T00:00:00Z"), Instant.parse("2026-04-28T22:59:59Z"));

            assertThat(result)
                    .extracting(GameSeriesOccurrence::localOccurrenceDate)
                    .containsExactly(LocalDate.of(2026, 4, 21));
        }
    }

    @Nested
    class FindActiveSeriesIds {

        @Test
        void returnsIdsOfActiveSeries() {
            GameSeries other = series();
            other.setId(301L);
            when(gameSeriesRepository.findByStatus(GameSeriesStatus.ACTIVE)).thenReturn(List.of(series(), other));

            assertThat(service.findActiveSeriesIds()).containsExactly(SERIES_ID, 301L);
        }
    }

    @Nested
    class FindForGroup {

        private final Scrollable scrollable = Scrollable.ofSize(10);

        @Test
        void member_getsTheRepositoryWindow_filteredByStatusWhenGiven() {
            Window<GameSeries> window = Window.from(List.of(series()), _ -> ScrollPosition.keyset(), false);
            when(gameSeriesRepository.findByGroupIdAndStatus(
                            GROUP_ID,
                            GameSeriesStatus.ACTIVE,
                            scrollable.position(),
                            scrollable.limit(),
                            scrollable.sort()))
                    .thenReturn(window);

            assertThat(service.findForGroup(GROUP_ID, GameSeriesStatus.ACTIVE, scrollable, principal()))
                    .isSameAs(window);
            verify(permissionContext).isAllowed(any(), any(), eq(PlaygroundResourceAction.LIST));
        }

        @Test
        void nonMember_getsEmptyWindowWithoutQuerying() {
            callerIsNonMember();

            assertThat(service.findForGroup(GROUP_ID, null, scrollable, principal()))
                    .isEmpty();
            verify(gameSeriesRepository, never()).findByGroupId(any(), any(), any(), any());
        }
    }

    @Nested
    class FindReadableByIds {

        @Test
        void filtersOutSeriesInGroupsTheCallerCannotRead_oneCheckPerGroup() {
            GameSeries readableA = series();
            GameSeries readableB = series();
            readableB.setId(301L);
            GameSeries hidden = series();
            hidden.setId(302L);
            hidden.setGroupId(500L);
            when(gameSeriesRepository.findAllById(any())).thenReturn(List.of(readableA, readableB, hidden));
            when(permissionContext.isAllowed(any(), any(), eq(PlaygroundResourceAction.READ)))
                    .thenAnswer(inv -> {
                        PermissionResource resource = inv.getArgument(1);
                        return GROUP_ID.toString()
                                .equals(resource.getAttributes()
                                        .get("groupId")
                                        .getAttributeValue()
                                        .toValue()
                                        .getStringValue());
                    });

            Map<Long, GameSeries> result = service.findReadableByIds(Set.of(SERIES_ID, 301L, 302L), principal());

            assertThat(result).containsOnlyKeys(SERIES_ID, 301L);
            verify(permissionContext, times(2)).isAllowed(any(), any(), eq(PlaygroundResourceAction.READ));
        }

        @Test
        void emptyInput_returnsEmpty() {
            assertThat(service.findReadableByIds(Set.of(), principal())).isEmpty();
            verify(gameSeriesRepository, never()).findAllById(any());
        }
    }

    @Nested
    class SkipDates {

        private final LocalDate date = LocalDate.of(2026, 5, 5);

        @Test
        void add_appendsDateInAscendingOrder() {
            GameSeries existing = series();
            existing.setSkipDates(new LocalDate[] {LocalDate.of(2026, 5, 12)});
            stubSeries(existing);

            GameSeries result = service.addGameSeriesSkipDate(SERIES_ID, date, principal());

            assertThat(result.getSkipDates()).containsExactly(date, LocalDate.of(2026, 5, 12));
        }

        @Test
        void add_existingDate_isNoOp() {
            GameSeries existing = series();
            existing.setSkipDates(new LocalDate[] {date});
            stubSeries(existing);

            GameSeries result = service.addGameSeriesSkipDate(SERIES_ID, date, principal());

            assertThat(result.getSkipDates()).containsExactly(date);
        }

        @Test
        void remove_dropsDate() {
            GameSeries existing = series();
            existing.setSkipDates(new LocalDate[] {date, LocalDate.of(2026, 5, 12)});
            stubSeries(existing);

            GameSeries result = service.removeGameSeriesSkipDate(SERIES_ID, date, principal());

            assertThat(result.getSkipDates()).containsExactly(LocalDate.of(2026, 5, 12));
        }

        @Test
        void remove_absentDate_isNoOp() {
            stubSeries(series());

            GameSeries result = service.removeGameSeriesSkipDate(SERIES_ID, date, principal());

            assertThat(result.getSkipDates()).isEmpty();
        }

        @Test
        void add_rejectsAMaterializedOccurrence_beforeTouchingTheArray() {
            GameSeries existing = series();
            stubSeries(existing);
            when(gameRepository.findBySourceSeriesIdAndSourceOccurrenceDate(SERIES_ID, date))
                    .thenReturn(Optional.of(new Game()));

            assertThatThrownBy(() -> service.addGameSeriesSkipDate(SERIES_ID, date, principal()))
                    .isInstanceOf(OccurrenceAlreadyMaterializedException.class);
            assertThat(existing.getSkipDates()).isEmpty();
            verify(gameSeriesRepository, never()).save(any());
            verify(occurrenceRsvpService, never()).tombstoneOccurrence(any(), any());
        }

        @Test
        void add_savesThenTombstonesTheOccurrence_withoutPromotion() {
            GameSeries existing = series();
            stubSeries(existing);

            service.addGameSeriesSkipDate(SERIES_ID, date, principal());

            InOrder order = inOrder(gameSeriesRepository, occurrenceRsvpService);
            order.verify(gameSeriesRepository).save(existing);
            order.verify(occurrenceRsvpService).tombstoneOccurrence(existing, date);
            verify(occurrenceRsvpService, never()).untombstoneOccurrence(any(), any());
        }

        @Test
        void add_existingDate_doesNotTombstoneAgain() {
            GameSeries existing = series();
            existing.setSkipDates(new LocalDate[] {date});
            stubSeries(existing);

            service.addGameSeriesSkipDate(SERIES_ID, date, principal());

            verify(occurrenceRsvpService, never()).tombstoneOccurrence(any(), any());
        }

        @Test
        void remove_savesThenUntombstonesThenSweepsStandings() {
            GameSeries existing = series();
            existing.setSkipDates(new LocalDate[] {date});
            stubSeries(existing);

            service.removeGameSeriesSkipDate(SERIES_ID, date, principal());

            InOrder order = inOrder(gameSeriesRepository, occurrenceRsvpService, standingRsvpService);
            order.verify(gameSeriesRepository).save(existing);
            order.verify(occurrenceRsvpService).untombstoneOccurrence(existing, date);
            order.verify(standingRsvpService).sweepForSeries(SERIES_ID);
        }

        @Test
        void remove_absentDate_touchesNoRsvps() {
            stubSeries(series());

            service.removeGameSeriesSkipDate(SERIES_ID, date, principal());

            verify(occurrenceRsvpService, never()).untombstoneOccurrence(any(), any());
            verify(standingRsvpService, never()).sweepForSeries(any());
        }

        @Test
        void add_authorizesBeforeTakingTheSeriesLock() {
            stubSeries(series());

            service.addGameSeriesSkipDate(SERIES_ID, date, principal());

            InOrder order = inOrder(gameSeriesRepository, permissionContext);
            order.verify(gameSeriesRepository).findGroupIdById(SERIES_ID);
            order.verify(permissionContext).isAllowed(any(), any(), eq(PlaygroundResourceAction.ADD_SKIP_DATE));
            order.verify(gameSeriesRepository).findByIdForUpdate(SERIES_ID);
            // No managed entity before the lock: a load-then-lock would version-check (spec §3.5).
            verify(gameSeriesRepository, never()).findById(any());
        }

        @Test
        void remove_takesTheSeriesLock() {
            stubSeries(series());

            service.removeGameSeriesSkipDate(SERIES_ID, date, principal());

            verify(gameSeriesRepository).findByIdForUpdate(SERIES_ID);
        }

        @Test
        void nonMember_throwsNotFound_withoutLocking() {
            stubSeries(series());
            callerIsNonMember();

            assertThatThrownBy(() -> service.addGameSeriesSkipDate(SERIES_ID, date, principal()))
                    .isInstanceOf(GameSeriesNotFoundException.class);
            verify(gameSeriesRepository, never()).findByIdForUpdate(any());
        }

        @Test
        void memberWithoutAdmin_throwsInsufficientGroupRole() {
            stubSeries(series());
            callerIsPlainMember();

            assertThatThrownBy(() -> service.removeGameSeriesSkipDate(SERIES_ID, date, principal()))
                    .isInstanceOf(InsufficientGroupRoleException.class);
        }

        @Test
        void archivedGroup_throwsGroupArchived() {
            stubSeries(series());
            groupIsArchived();

            assertThatThrownBy(() -> service.addGameSeriesSkipDate(SERIES_ID, date, principal()))
                    .isInstanceOf(GroupArchivedException.class);
            verify(gameSeriesRepository, never()).save(any());
        }
    }
}
