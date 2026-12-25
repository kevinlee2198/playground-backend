package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.geo.Location;
import com.wilton.playground.common.exception.RateLimitedException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.SizeExceededException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.service.geo.LocationService;
import com.wilton.playground.common.shared.GameRole;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.dto.sport.ParticipantMetadataInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.basketball.BasketballParticipantMetadataInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.tennis.TennisParticipantMetadataInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.tennis.TennisSetScoreInputGraphQLDto;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameMember;
import com.wilton.playground.core.domain.GameOrigin;
import com.wilton.playground.core.domain.GuestParticipant;
import com.wilton.playground.core.domain.GuestSource;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.domain.sport.BasketballGameMetadata;
import com.wilton.playground.core.domain.sport.TennisFormat;
import com.wilton.playground.core.domain.sport.TennisGameMetadata;
import com.wilton.playground.core.exception.GameSettingNotAllowedException;
import com.wilton.playground.core.exception.LoggedGameInputException;
import com.wilton.playground.core.exception.NameBlankException;
import com.wilton.playground.core.exception.PlayerAlreadyInGameException;
import com.wilton.playground.core.exception.PlayerNotAddableException;
import com.wilton.playground.core.repository.GameMemberRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GuestParticipantRepository;
import com.wilton.playground.core.repository.IndividualParticipantRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.ParticipantMetadataService;
import com.wilton.playground.core.service.dto.GamePlayerRequest;
import com.wilton.playground.core.service.dto.GameStart;
import com.wilton.playground.core.service.dto.LogGameRequest;
import com.wilton.playground.core.service.dto.LogGameSideRequest;
import com.wilton.playground.core.service.dto.sport.BasketballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.TennisGameMetadataRequest;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.FollowService;
import java.lang.reflect.Constructor;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;

class GameRecordingServiceImplTest {

    private static final Long CALLER_ID = 7L;
    private static final Long GAME_ID = 100L;
    private static final Instant NOW = Instant.parse("2026-06-15T12:00:00Z");
    private static final UUID REQUEST_ID = UUID.fromString("0b6f0c4e-8d1a-4c3e-9a57-2f1d6c9e4b11");
    private static final GameStart YESTERDAY_IN_CHICAGO =
            new GameStart(LocalDate.of(2026, 6, 14), null, "America/Chicago");
    private static final TennisGameMetadataRequest SINGLES =
            new TennisGameMetadataRequest(TennisFormat.SINGLES, null, null);
    private static final TennisGameMetadataRequest DOUBLES =
            new TennisGameMetadataRequest(TennisFormat.DOUBLES, null, null);
    private static final BasketballGameMetadataRequest FIVE_ON_FIVE =
            new BasketballGameMetadataRequest(BasketballFormat.FIVE_ON_FIVE, null);

    @Mock
    private PermissionService permissionService;

    @Mock
    private GameRepository gameRepository;

    @Mock
    private GameService gameService;

    @Mock
    private GameMemberRepository gameMemberRepository;

    @Mock
    private PlaygroundUserRepository playgroundUserRepository;

    @Mock
    private LocationService locationService;

    @Mock
    private GameMetadataService gameMetadataService;

    @Mock
    private ParticipantMetadataService participantMetadataService;

    @Mock
    private TeamInstanceRepository teamInstanceRepository;

    @Mock
    private IndividualParticipantRepository individualParticipantRepository;

    @Mock
    private GuestParticipantRepository guestParticipantRepository;

    @Mock
    private FollowService followService;

    @Mock
    private RecordedGamePlayers recordedGamePlayers;

    private GameRecordingServiceImpl service;
    private final PlaygroundPrincipal caller = TestConstants.principal(CALLER_ID);
    private final PlaygroundUser callerReference = new PlaygroundUser();
    private final AtomicLong nextId = new AtomicLong(500L);

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new GameRecordingServiceImpl(
                permissionService,
                gameRepository,
                gameService,
                gameMemberRepository,
                playgroundUserRepository,
                locationService,
                gameMetadataService,
                participantMetadataService,
                teamInstanceRepository,
                individualParticipantRepository,
                guestParticipantRepository,
                followService,
                recordedGamePlayers,
                Clock.fixed(NOW, ZoneOffset.UTC));

        when(permissionService.hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class)))
                .thenReturn(Map.of(PlaygroundResourceAction.CREATE, true));
        when(gameRepository.saveAndFlush(any(Game.class))).thenAnswer(inv -> {
            Game game = inv.getArgument(0);
            game.setId(GAME_ID);
            return game;
        });
        callerReference.setId(CALLER_ID);
        when(playgroundUserRepository.getReferenceById(CALLER_ID)).thenReturn(callerReference);
        when(gameMetadataService.createGameMetadata(any(Game.class), any(GameMetadataRequest.class)))
                .thenAnswer(inv -> metadataEntityFor(inv.getArgument(1)));
        when(teamInstanceRepository.save(any(TeamInstance.class))).thenAnswer(inv -> {
            TeamInstance teamInstance = inv.getArgument(0);
            teamInstance.setId(nextId.incrementAndGet());
            return teamInstance;
        });
        when(individualParticipantRepository.save(any(IndividualParticipant.class)))
                .thenAnswer(inv -> {
                    IndividualParticipant participant = inv.getArgument(0);
                    participant.setId(nextId.incrementAndGet());
                    return participant;
                });
        when(guestParticipantRepository.save(any(GuestParticipant.class))).thenAnswer(inv -> {
            GuestParticipant guest = inv.getArgument(0);
            guest.setId(nextId.incrementAndGet());
            return guest;
        });
    }

    @Nested
    class Authorization {

        @Test
        void anonymousOrDeniedCreate_throwsAccessDenied_savesNothing() {
            when(permissionService.hasPermission(
                            any(PermissionPrincipal.class), any(PermissionActionsOnResource.class)))
                    .thenReturn(Map.of(PlaygroundResourceAction.CREATE, false));
            LogGameRequest request = request(SINGLES, side(null, me()), side(null, guest("Dave")));

            assertThatThrownBy(() -> service.logGame(request, SecurityUtil.getAnonymousUser()))
                    .isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> service.logGame(request, caller)).isInstanceOf(AccessDeniedException.class);

            verify(gameRepository, never()).findByResultRecordedByIdAndRecordRequestId(any(), any());
            verify(gameRepository, never()).saveAndFlush(any());
            verifyNoInteractions(
                    gameMemberRepository,
                    gameMetadataService,
                    teamInstanceRepository,
                    individualParticipantRepository,
                    guestParticipantRepository,
                    locationService);
        }
    }

    @Nested
    class Saving {

        @Test
        void saves_complete_logged_selfReport_withRecording() {
            Game result = service.logGame(request(SINGLES, side(null, me()), side(null, guest("Dave"))), caller);

            ArgumentCaptor<Game> saved = ArgumentCaptor.forClass(Game.class);
            verify(gameRepository).saveAndFlush(saved.capture());
            Game game = saved.getValue();
            assertThat(result).isSameAs(game);
            assertThat(game.getSportType()).isEqualTo(SportType.TENNIS);
            assertThat(game.getGameStatus()).isEqualTo(GameStatus.COMPLETE);
            assertThat(game.getOrigin()).isEqualTo(GameOrigin.LOGGED);
            assertThat(game.getStatEntryMode()).isEqualTo(StatEntryMode.SELF_REPORT);
            assertThat(game.getVisibility()).isEqualTo(GameVisibility.PRIVATE);
            assertThat(game.getResultRecordedAt()).isEqualTo(NOW);
            assertThat(game.getResultRecordedById()).isEqualTo(CALLER_ID);
            assertThat(game.getRecordRequestId()).isEqualTo(REQUEST_ID);
            assertThat(game.getStartDay()).isEqualTo(LocalDate.of(2026, 6, 14));
            assertThat(game.getStartDate()).isEqualTo(Instant.parse("2026-06-14T05:00:00Z"));
            assertThat(game.getEndDate()).isNull();
            assertThat(game.getDescription()).isEqualTo("Sunday hit");

            ArgumentCaptor<GameMember> member = ArgumentCaptor.forClass(GameMember.class);
            verify(gameMemberRepository).save(member.capture());
            assertThat(member.getValue().getGame()).isSameAs(game);
            assertThat(member.getValue().getUser()).isSameAs(callerReference);
            assertThat(member.getValue().getRole()).isEqualTo(GameRole.OWNER);
            verify(gameMetadataService).createGameMetadata(game, SINGLES);
        }

        @Test
        void logGame_setsAShareToken() {
            service.logGame(request(SINGLES, side(null, me()), side(null, guest("Dave"))), caller);

            ArgumentCaptor<Game> saved = ArgumentCaptor.forClass(Game.class);
            verify(gameRepository).saveAndFlush(saved.capture());
            String token = saved.getValue().getShareToken();
            assertThat(token != null && token.matches("^[A-Za-z0-9_-]{22}$")).isTrue();
        }

        @Test
        void withoutScores_scoreRecordedFalse_andNoMetadataUpdate() {
            Game game = service.logGame(request(SINGLES, side(null, me()), side(null, guest("Dave"))), caller);

            assertThat(game.isScoreRecorded()).isFalse();
            verify(participantMetadataService, times(2)).createIndividualMetadata(any(IndividualParticipant.class));
            verify(participantMetadataService, never()).updateIndividualMetadata(any(), any(), any());
            verify(participantMetadataService, never()).updateTeamMetadata(any(), any(), any());
        }

        @Test
        void withScores_scoreRecordedTrue_updatesBothSides() {
            ParticipantMetadataInputGraphQLDto home = basketballScore(21);
            ParticipantMetadataInputGraphQLDto away = basketballScore(17);

            Game game = service.logGame(
                    request(
                            FIVE_ON_FIVE,
                            scored(side("Hoopers", me()), home),
                            scored(side("Rivals", guest("Ann")), away)),
                    caller);

            assertThat(game.isScoreRecorded()).isTrue();
            List<TeamInstance> teams = savedTeams();
            verify(participantMetadataService).createTeamMetadata(teams.get(0));
            verify(participantMetadataService).createTeamMetadata(teams.get(1));
            verify(participantMetadataService).updateTeamMetadata(teams.get(0).getId(), SportType.BASKETBALL, home);
            verify(participantMetadataService).updateTeamMetadata(teams.get(1).getId(), SportType.BASKETBALL, away);
        }

        @Test
        void withScores_singles_updatesEachParticipantWithItsOwnScore() {
            ParticipantMetadataInputGraphQLDto winner = tennisScore(2);
            ParticipantMetadataInputGraphQLDto loser = tennisScore(0);

            Game game = service.logGame(
                    request(SINGLES, scored(side(null, me()), winner), scored(side(null, guest("Dave")), loser)),
                    caller);

            assertThat(game.isScoreRecorded()).isTrue();
            ArgumentCaptor<IndividualParticipant> participants = ArgumentCaptor.forClass(IndividualParticipant.class);
            verify(individualParticipantRepository, times(2)).save(participants.capture());
            Long first = participants.getAllValues().get(0).getId();
            Long second = participants.getAllValues().get(1).getId();
            verify(participantMetadataService).updateIndividualMetadata(first, SportType.TENNIS, winner);
            verify(participantMetadataService).updateIndividualMetadata(second, SportType.TENNIS, loser);
            verify(participantMetadataService, never()).updateTeamMetadata(any(), any(), any());
        }

        @Test
        void teamSideNamedWithNoPlayers_isAccepted() {
            service.logGame(request(FIVE_ON_FIVE, side(null, me()), side("Rivals")), caller);

            List<TeamInstance> teams = savedTeams();
            assertThat(teams).hasSize(2);
            assertThat(teams.get(0).getRoster()).containsExactly(callerReference);
            assertThat(teams.get(1).getName()).isEqualTo("Rivals");
            assertThat(teams.get(1).getRoster()).isEmpty();
            assertThat(teams.get(1).getGuests()).isEmpty();
        }

        @Test
        void basketballSideWith50Guests_isAccepted() {
            GamePlayerRequest[] guests = new GamePlayerRequest[50];
            for (int i = 0; i < guests.length; i++) {
                guests[i] = guest("Guest " + i);
            }

            service.logGame(request(FIVE_ON_FIVE, side(null, me()), side(null, guests)), caller);

            assertThat(savedTeams().get(1).getGuests()).hasSize(50);
            verify(guestParticipantRepository, times(50)).save(any(GuestParticipant.class));
        }

        @Test
        void loggerNotListed_ownsTheGame_butIsOnNoSide() {
            service.logGame(request(SINGLES, side(null, guest("Dave")), side(null, guest("Ann"))), caller);

            ArgumentCaptor<GameMember> member = ArgumentCaptor.forClass(GameMember.class);
            verify(gameMemberRepository).save(member.capture());
            assertThat(member.getValue().getUser()).isSameAs(callerReference);
            assertThat(member.getValue().getRole()).isEqualTo(GameRole.OWNER);
            ArgumentCaptor<IndividualParticipant> participants = ArgumentCaptor.forClass(IndividualParticipant.class);
            verify(individualParticipantRepository, times(2)).save(participants.capture());
            assertThat(participants.getAllValues()).allSatisfy(participant -> {
                assertThat(participant.getUserId()).isNull();
                assertThat(participant.getGuestParticipantId()).isNotNull();
            });
        }

        @Test
        void location_isSavedAfterTheGameIsFlushed() {
            Location location = new Location();
            Location savedLocation = new Location();
            savedLocation.setId(42L);
            when(locationService.saveLocation(location)).thenReturn(savedLocation);

            Game game = service.logGame(
                    requestWithLocation(SINGLES, location, side(null, me()), side(null, guest("Dave"))), caller);

            InOrder order = inOrder(gameRepository, locationService);
            order.verify(gameRepository).saveAndFlush(game);
            order.verify(locationService).saveLocation(location);
            assertThat(game.getLocation()).isSameAs(savedLocation);
        }

        @Test
        void flushesAfterTheLastWrite_beforeReturning() {
            service.logGame(
                    request(
                            FIVE_ON_FIVE,
                            scored(side(null, me()), basketballScore(21)),
                            scored(side(null, guest("Ann")), basketballScore(17))),
                    caller);

            InOrder order = inOrder(gameRepository, participantMetadataService);
            order.verify(gameRepository).saveAndFlush(any(Game.class));
            order.verify(participantMetadataService, times(2))
                    .updateTeamMetadata(any(), eq(SportType.BASKETBALL), any());
            order.verify(gameRepository).flush();
        }

        @Test
        void neverPublishesAGameStartedEvent() {
            for (Constructor<?> constructor : GameRecordingServiceImpl.class.getDeclaredConstructors()) {
                assertThat(Arrays.asList(constructor.getParameterTypes()))
                        .doesNotContain(
                                GameEventPublisher.class, ApplicationEventPublisher.class, GameLifecycleService.class);
            }
        }
    }

    @Nested
    class InputRules {

        @Test
        void scoreOnOneSideOnly_isInput() {
            assertRefused(
                    request(FIVE_ON_FIVE, scored(side(null, me()), basketballScore(21)), side(null, guest("Ann"))),
                    LoggedGameInputException.class);
            assertRefused(
                    request(FIVE_ON_FIVE, side(null, me()), scored(side(null, guest("Ann")), basketballScore(17))),
                    LoggedGameInputException.class);
        }

        @Test
        void logGame_public_isAccepted_protected_isRefused() {
            assertRefused(singles(null, GameVisibility.PROTECTED), GameSettingNotAllowedException.class);

            Game game = service.logGame(singles(null, GameVisibility.PUBLIC), caller);

            assertThat(game.getVisibility()).isEqualTo(GameVisibility.PUBLIC);
            verify(gameRepository).saveAndFlush(game);
        }

        @Test
        void caption_atTheLimit_isAccepted_oneOver_isTooLong() {
            assertRefused(singles("c".repeat(1001), GameVisibility.PRIVATE), SizeExceededException.class);

            Game game = service.logGame(singles("c".repeat(1000), GameVisibility.PRIVATE), caller);

            assertThat(game.getDescription()).hasSize(1000);
        }

        private static LogGameRequest singles(String caption, GameVisibility visibility) {
            return new LogGameRequest(
                    REQUEST_ID,
                    SportType.TENNIS,
                    SINGLES,
                    YESTERDAY_IN_CHICAGO,
                    List.of(side(null, me()), side(null, guest("Dave"))),
                    caption,
                    null,
                    visibility);
        }

        @Test
        void twoPeopleOnOneSideOfSingles_areTooMany() {
            assertRefused(
                    request(SINGLES, side(null, me(), guest("Dave")), side(null, guest("Ann"))),
                    SizeExceededException.class);
        }

        @Test
        void singlesSideWithAName_isRefused() {
            assertRefused(
                    request(SINGLES, side(null, me()), side("The Ann", guest("Ann"))),
                    GameSettingNotAllowedException.class);
        }

        @Test
        void threeGuestsOnOneSideOfDoubles_areTooMany() {
            assertRefused(
                    request(
                            DOUBLES,
                            side(null, me(), guest("Dave")),
                            side(null, guest("Ann"), guest("Bo"), guest("Cy"))),
                    SizeExceededException.class);
        }

        @Test
        void sideWithNobody_isInput() {
            assertRefused(request(FIVE_ON_FIVE, side(null, me()), side(null)), LoggedGameInputException.class);
            assertRefused(request(SINGLES, side(null, me()), side(null)), LoggedGameInputException.class);
        }

        @Test
        void formatRefusal_happensBeforeAnyInsert() {
            assertRefused(
                    request(SINGLES, side(null, me()), side("Named", guest("Ann"))),
                    GameSettingNotAllowedException.class);

            verifyNoInteractions(
                    gameMemberRepository,
                    gameMetadataService,
                    teamInstanceRepository,
                    individualParticipantRepository,
                    guestParticipantRepository);
        }
    }

    @Nested
    class OtherAccounts {

        private static final Long FRIEND_ID = 8L;

        @BeforeEach
        void everyAccountExists() {
            when(playgroundUserRepository.findIdsByIdIn(any())).thenAnswer(inv -> new HashSet<>(inv.getArgument(0)));
        }

        @Test
        void otherAccount_existsAndUnblocked_isSaved_thenAddedOnce() {
            service.logGame(request(SINGLES, side(null, me()), side(null, account(FRIEND_ID))), caller);

            ArgumentCaptor<IndividualParticipant> participants = ArgumentCaptor.forClass(IndividualParticipant.class);
            verify(individualParticipantRepository, times(2)).save(participants.capture());
            assertThat(participants.getAllValues())
                    .extracting(IndividualParticipant::getUserId)
                    .containsExactly(CALLER_ID, FRIEND_ID);
            verify(playgroundUserRepository).findIdsByIdIn(Set.of(FRIEND_ID));
            verify(followService).blockedAmong(Set.of(FRIEND_ID), Set.of(CALLER_ID));
            InOrder order = inOrder(individualParticipantRepository, recordedGamePlayers);
            order.verify(individualParticipantRepository, times(2)).save(any(IndividualParticipant.class));
            order.verify(recordedGamePlayers).added(GAME_ID, Set.of(FRIEND_ID), CALLER_ID);
            verifyNoMoreInteractions(recordedGamePlayers);
        }

        @Test
        void sameAccountTwice_duplicate_beforeAnyLookup() {
            assertRefused(
                    request(
                            DOUBLES,
                            side(null, me(), account(FRIEND_ID)),
                            side(null, account(FRIEND_ID), guest("Ann"))),
                    PlayerAlreadyInGameException.class);

            verify(gameRepository).findByResultRecordedByIdAndRecordRequestId(CALLER_ID, REQUEST_ID);
            verifyNoMoreInteractions(gameRepository);
            verifyNoInteractions(
                    playgroundUserRepository,
                    followService,
                    recordedGamePlayers,
                    gameMemberRepository,
                    locationService);
        }

        @Test
        void callerTwice_stillDuplicate() {
            assertRefused(
                    request(FIVE_ON_FIVE, side(null, guest("Ann"), me()), side(null, guest("Bo"), me())),
                    PlayerAlreadyInGameException.class);
        }

        @Test
        void missingAccount_userNotFound_firstMissingInInputOrder_nothingSaved() {
            doReturn(Set.of(9L)).when(playgroundUserRepository).findIdsByIdIn(any());

            assertThatThrownBy(() -> service.logGame(
                            request(DOUBLES, side(null, me(), account(30L)), side(null, account(9L), account(4L))),
                            caller))
                    .isInstanceOfSatisfying(ResourceNotFoundException.class, e -> {
                        assertThat(e.getResourceName()).isEqualTo("user");
                        assertThat(e.getFieldValue()).isEqualTo(30L);
                    });

            verify(playgroundUserRepository).findIdsByIdIn(Set.of(30L, 9L, 4L));
            verify(gameRepository, never()).saveAndFlush(any());
            verifyNoInteractions(followService, recordedGamePlayers, gameMemberRepository, teamInstanceRepository);
        }

        @Test
        void blockedAccount_playerNotAddable_nothingSaved() {
            when(followService.blockedAmong(Set.of(FRIEND_ID), Set.of(CALLER_ID)))
                    .thenReturn(Set.of(FRIEND_ID));

            assertThatThrownBy(() ->
                            service.logGame(request(SINGLES, side(null, me()), side(null, account(FRIEND_ID))), caller))
                    .isInstanceOf(PlayerNotAddableException.class);

            verify(gameRepository, never()).saveAndFlush(any());
            verifyNoInteractions(
                    recordedGamePlayers, gameMemberRepository, individualParticipantRepository, locationService);
        }

        @Test
        void accountChecks_runAfterTheRateLimit_andBeforeTheInsert() {
            service.logGame(request(SINGLES, side(null, me()), side(null, account(FRIEND_ID))), caller);

            InOrder order = inOrder(gameRepository, playgroundUserRepository, followService);
            order.verify(gameRepository)
                    .countByResultRecordedByIdAndOriginAndResultRecordedAtAfter(any(), any(), any());
            order.verify(playgroundUserRepository).findIdsByIdIn(any());
            order.verify(followService).blockedAmong(any(), any());
            order.verify(gameRepository).saveAndFlush(any(Game.class));
        }

        @Test
        void callerOnly_addedNotCalled() {
            service.logGame(request(SINGLES, side(null, me()), side(null, guest("Dave"))), caller);

            verify(playgroundUserRepository, never()).findIdsByIdIn(any());
            verifyNoInteractions(followService, recordedGamePlayers);
        }

        @Test
        void replay_addedNotCalledAgain() {
            Game saved = new Game();
            saved.setId(77L);
            when(gameRepository.findByResultRecordedByIdAndRecordRequestId(CALLER_ID, REQUEST_ID))
                    .thenReturn(Optional.of(saved));
            when(gameService.isReadable(saved, caller)).thenReturn(true);

            assertThat(service.logGame(request(SINGLES, side(null, me()), side(null, account(FRIEND_ID))), caller))
                    .isSameAs(saved);

            verify(playgroundUserRepository, never()).findIdsByIdIn(any());
            verifyNoInteractions(followService, recordedGamePlayers);
        }
    }

    @Nested
    class ReusedGuests {

        private static final Long FRIEND_ID = 8L;

        @BeforeEach
        void everyAccountExists() {
            when(playgroundUserRepository.findIdsByIdIn(any())).thenAnswer(inv -> new HashSet<>(inv.getArgument(0)));
        }

        @Test
        void sameGuestTwice_duplicate_beforeAnyLookup() {
            assertRefused(
                    request(DOUBLES, side(null, me(), ownGuest(3L)), side(null, ownGuest(3L), guest("Ann"))),
                    PlayerAlreadyInGameException.class);

            verify(gameRepository).findByResultRecordedByIdAndRecordRequestId(CALLER_ID, REQUEST_ID);
            verifyNoMoreInteractions(gameRepository);
            verifyNoInteractions(
                    guestParticipantRepository,
                    playgroundUserRepository,
                    followService,
                    recordedGamePlayers,
                    gameMemberRepository,
                    locationService);
        }

        @Test
        void sameGuestTwiceInOneSide_duplicate() {
            assertRefused(
                    request(DOUBLES, side(null, me()), side(null, ownGuest(3L), ownGuest(3L))),
                    PlayerAlreadyInGameException.class);

            verifyNoInteractions(guestParticipantRepository);
        }

        @Test
        void accountAndGuestWithTheSameNumber_notADuplicate() {
            stubOwnGuests(ownedGuest(CALLER_ID));

            service.logGame(request(SINGLES, side(null, me()), side(null, ownGuest(CALLER_ID))), caller);

            ArgumentCaptor<IndividualParticipant> participants = ArgumentCaptor.forClass(IndividualParticipant.class);
            verify(individualParticipantRepository, times(2)).save(participants.capture());
            assertThat(participants.getAllValues().get(0).getUserId()).isEqualTo(CALLER_ID);
            assertThat(participants.getAllValues().get(1).getGuestParticipantId())
                    .isEqualTo(CALLER_ID);
        }

        @Test
        void ownGuest_team_loadedInstanceAttached_noNewGuestSaved() {
            GuestParticipant loaded = ownedGuest(3L);
            stubOwnGuests(loaded);

            service.logGame(request(FIVE_ON_FIVE, side(null, me()), side(null, ownGuest(3L))), caller);

            assertThat(savedTeams().get(1).getGuests()).singleElement().isSameAs(loaded);
            verify(guestParticipantRepository, never()).save(any(GuestParticipant.class));
        }

        @Test
        void ownGuest_singles_setsTheGuestParticipantId() {
            stubOwnGuests(ownedGuest(3L));

            service.logGame(request(SINGLES, side(null, me()), side(null, ownGuest(3L))), caller);

            ArgumentCaptor<IndividualParticipant> participants = ArgumentCaptor.forClass(IndividualParticipant.class);
            verify(individualParticipantRepository, times(2)).save(participants.capture());
            assertThat(participants.getAllValues().get(1).getGuestParticipantId())
                    .isEqualTo(3L);
            assertThat(participants.getAllValues().get(1).getUserId()).isNull();
            verify(guestParticipantRepository, never()).save(any(GuestParticipant.class));
        }

        @Test
        void missingOrForeignGuest_notFound_nothingSaved() {
            stubOwnGuests(ownedGuest(2L));

            assertRefused(
                    request(FIVE_ON_FIVE, side(null, me(), ownGuest(5L)), side(null, ownGuest(2L), ownGuest(3L))),
                    ResourceNotFoundException.class);

            verify(guestParticipantRepository, never()).save(any(GuestParticipant.class));
            verifyNoInteractions(
                    gameMemberRepository,
                    gameMetadataService,
                    teamInstanceRepository,
                    individualParticipantRepository,
                    recordedGamePlayers,
                    locationService);
        }

        @Test
        void guestCheck_afterTheRateLimit_beforeTheAccountChecks_andTheInsert() {
            stubOwnGuests(ownedGuest(3L));

            service.logGame(
                    request(DOUBLES, side(null, me(), account(FRIEND_ID)), side(null, ownGuest(3L), guest("Ann"))),
                    caller);

            InOrder order =
                    inOrder(gameRepository, guestParticipantRepository, playgroundUserRepository, followService);
            order.verify(gameRepository)
                    .countByResultRecordedByIdAndOriginAndResultRecordedAtAfter(any(), any(), any());
            order.verify(guestParticipantRepository).findByIdInAndAddedByUserIdAndSource(any(), any(), any());
            order.verify(playgroundUserRepository).findIdsByIdIn(any());
            order.verify(followService).blockedAmong(any(), any());
            order.verify(gameRepository).saveAndFlush(any(Game.class));
        }

        @Test
        void guestQuery_scopedToTheCallerAndOrganizer() {
            stubOwnGuests(ownedGuest(3L), ownedGuest(5L));

            service.logGame(request(DOUBLES, side(null, me(), ownGuest(3L)), side(null, ownGuest(5L))), caller);

            ArgumentCaptor<Collection<Long>> ids = ArgumentCaptor.captor();
            verify(guestParticipantRepository)
                    .findByIdInAndAddedByUserIdAndSource(ids.capture(), eq(CALLER_ID), eq(GuestSource.ORGANIZER));
            assertThat(ids.getValue()).containsExactlyInAnyOrder(3L, 5L);
        }

        @Test
        void noGuestIds_noGuestQuery() {
            service.logGame(request(SINGLES, side(null, me()), side(null, guest("Dave"))), caller);

            verify(guestParticipantRepository, never()).findByIdInAndAddedByUserIdAndSource(any(), any(), any());
        }

        @Test
        void replay_skipsTheGuestCheck() {
            Game saved = new Game();
            saved.setId(77L);
            when(gameRepository.findByResultRecordedByIdAndRecordRequestId(CALLER_ID, REQUEST_ID))
                    .thenReturn(Optional.of(saved));
            when(gameService.isReadable(saved, caller)).thenReturn(true);

            assertThat(service.logGame(request(SINGLES, side(null, me()), side(null, ownGuest(3L))), caller))
                    .isSameAs(saved);

            verifyNoInteractions(guestParticipantRepository);
        }

        @Test
        void reusedGuest_neverPassedToAdded() {
            stubOwnGuests(ownedGuest(9L));

            service.logGame(
                    request(DOUBLES, side(null, me(), account(FRIEND_ID)), side(null, ownGuest(9L), guest("Ann"))),
                    caller);

            verify(recordedGamePlayers).added(GAME_ID, Set.of(FRIEND_ID), CALLER_ID);
            verifyNoMoreInteractions(recordedGamePlayers);
        }

        private void stubOwnGuests(GuestParticipant... guests) {
            when(guestParticipantRepository.findByIdInAndAddedByUserIdAndSource(
                            any(), eq(CALLER_ID), eq(GuestSource.ORGANIZER)))
                    .thenReturn(List.of(guests));
        }

        private static GuestParticipant ownedGuest(Long id) {
            GuestParticipant guest = new GuestParticipant();
            guest.setId(id);
            guest.setAddedByUserId(CALLER_ID);
            guest.setSource(GuestSource.ORGANIZER);
            return guest;
        }
    }

    private static GamePlayerRequest account(Long userId) {
        return new GamePlayerRequest(userId, null, null);
    }

    private static GamePlayerRequest ownGuest(Long guestId) {
        return new GamePlayerRequest(null, guestId, null);
    }

    @Nested
    class Names {

        @Test
        void guests_areOrganizerGuests_ownedByTheCaller_nameStripped() {
            service.logGame(request(SINGLES, side(null, me()), side(null, guest("  Dave 　"))), caller);

            ArgumentCaptor<GuestParticipant> guest = ArgumentCaptor.forClass(GuestParticipant.class);
            verify(guestParticipantRepository).save(guest.capture());
            assertThat(guest.getValue().getDisplayName()).isEqualTo("Dave");
            assertThat(guest.getValue().getAddedByUserId()).isEqualTo(CALLER_ID);
            assertThat(guest.getValue().getSource()).isEqualTo(GuestSource.ORGANIZER);
            ArgumentCaptor<IndividualParticipant> participants = ArgumentCaptor.forClass(IndividualParticipant.class);
            verify(individualParticipantRepository, times(2)).save(participants.capture());
            assertThat(participants.getAllValues().get(0).getUserId()).isEqualTo(CALLER_ID);
            assertThat(participants.getAllValues().get(1).getGuestParticipantId())
                    .isEqualTo(guest.getValue().getId());
        }

        @Test
        void guestNameOfIdeographicSpaces_isNameBlank_nothingSaved() {
            for (String blank : List.of("　　", "\u001C")) {
                assertRefused(request(SINGLES, side(null, me()), side(null, guest(blank))), NameBlankException.class);
            }

            verifyNoInteractions(guestParticipantRepository, individualParticipantRepository, gameMemberRepository);
        }

        @Test
        void sideNameOfIdeographicSpaces_isNameBlank() {
            assertRefused(request(FIVE_ON_FIVE, side(null, me()), side("　", guest("Ann"))), NameBlankException.class);
        }

        @Test
        void sideName_isStoredStripped() {
            service.logGame(request(FIVE_ON_FIVE, side("  Hoopers 　", me()), side("Rivals")), caller);

            assertThat(savedTeams().get(0).getName()).isEqualTo("Hoopers");
        }

        @Test
        void guestName_over50_isTooLong() {
            assertRefused(
                    request(SINGLES, side(null, me()), side(null, guest("g".repeat(51)))), SizeExceededException.class);
        }

        @Test
        void sideName_over50_isTooLong() {
            assertRefused(
                    request(FIVE_ON_FIVE, side("s".repeat(51), me()), side("Rivals")), SizeExceededException.class);
        }

        @Test
        void names_of50OnceStripped_areAccepted() {
            service.logGame(
                    request(
                            FIVE_ON_FIVE,
                            side(" " + "s".repeat(50) + " ", me()),
                            side(null, guest(" " + "g".repeat(50) + " "))),
                    caller);

            assertThat(savedTeams().get(0).getName()).hasSize(50);
        }
    }

    @Nested
    class Replay {

        private final Game saved = savedGame();

        @Test
        void replay_returnsTheSavedGame_beforeValidationAndRateLimit() {
            when(gameRepository.findByResultRecordedByIdAndRecordRequestId(CALLER_ID, REQUEST_ID))
                    .thenReturn(Optional.of(saved));
            when(gameService.isReadable(saved, caller)).thenReturn(true);
            LogGameRequest playedNextWeek = new LogGameRequest(
                    REQUEST_ID,
                    SportType.TENNIS,
                    SINGLES,
                    new GameStart(LocalDate.of(2026, 6, 22), null, "America/Chicago"),
                    List.of(side(null, me()), side(null, guest("Dave"))),
                    null,
                    null,
                    GameVisibility.PRIVATE);

            assertThat(service.logGame(playedNextWeek, caller)).isSameAs(saved);

            verify(gameRepository, never())
                    .countByResultRecordedByIdAndOriginAndResultRecordedAtAfter(any(), any(), any());
            verify(gameRepository, never()).saveAndFlush(any());
            verifyNoInteractions(
                    gameMemberRepository,
                    gameMetadataService,
                    teamInstanceRepository,
                    individualParticipantRepository,
                    guestParticipantRepository,
                    locationService);
        }

        @Test
        void replay_lookupIsByTheCaller_notTheRequestIdAlone() {
            when(gameRepository.findByResultRecordedByIdAndRecordRequestId(8L, REQUEST_ID))
                    .thenReturn(Optional.of(saved));
            when(gameService.isReadable(any(Game.class), eq(caller))).thenReturn(true);

            Game result = service.logGame(request(SINGLES, side(null, me()), side(null, guest("Dave"))), caller);

            assertThat(result).isNotSameAs(saved);
            assertThat(result.getRecordRequestId()).isEqualTo(REQUEST_ID);
            verify(gameRepository).findByResultRecordedByIdAndRecordRequestId(CALLER_ID, REQUEST_ID);
            verify(gameRepository).saveAndFlush(result);
        }

        @Test
        void replay_unreadableGame_isAccessDenied() {
            when(gameRepository.findByResultRecordedByIdAndRecordRequestId(CALLER_ID, REQUEST_ID))
                    .thenReturn(Optional.of(saved));
            when(gameService.isReadable(saved, caller)).thenReturn(false);

            assertThatThrownBy(() ->
                            service.logGame(request(SINGLES, side(null, me()), side(null, guest("Dave"))), caller))
                    .isInstanceOf(AccessDeniedException.class);

            verify(gameRepository, never()).saveAndFlush(any());
            verify(gameRepository, never())
                    .countByResultRecordedByIdAndOriginAndResultRecordedAtAfter(any(), any(), any());
        }

        @Test
        void findLoggedGame_unreadableGame_isAccessDenied() {
            when(gameRepository.findByResultRecordedByIdAndRecordRequestId(CALLER_ID, REQUEST_ID))
                    .thenReturn(Optional.of(saved));
            when(gameService.isReadable(saved, caller)).thenReturn(false);

            assertThatThrownBy(() -> service.findLoggedGame(CALLER_ID, REQUEST_ID, caller))
                    .isInstanceOf(AccessDeniedException.class);
        }

        private static Game savedGame() {
            Game game = new Game();
            game.setId(77L);
            return game;
        }
    }

    @Nested
    class HourlyLimit {

        @Test
        void twentiethInTheHour_isAllowed_twentyFirstIsRateLimited() {
            LogGameRequest request = request(SINGLES, side(null, me()), side(null, guest("Dave")));
            when(gameRepository.countByResultRecordedByIdAndOriginAndResultRecordedAtAfter(any(), any(), any()))
                    .thenReturn(19L, 20L);

            service.logGame(request, caller);
            assertThatThrownBy(() -> service.logGame(request, caller)).isInstanceOf(RateLimitedException.class);

            verify(gameRepository, times(1)).saveAndFlush(any());
        }

        @Test
        void rateLimit_countsFromClockMinusOneHour_loggedOnly() {
            service.logGame(request(SINGLES, side(null, me()), side(null, guest("Dave"))), caller);

            ArgumentCaptor<Long> recorder = ArgumentCaptor.forClass(Long.class);
            ArgumentCaptor<GameOrigin> origin = ArgumentCaptor.forClass(GameOrigin.class);
            ArgumentCaptor<Instant> after = ArgumentCaptor.forClass(Instant.class);
            verify(gameRepository)
                    .countByResultRecordedByIdAndOriginAndResultRecordedAtAfter(
                            recorder.capture(), origin.capture(), after.capture());
            assertThat(recorder.getValue()).isEqualTo(CALLER_ID);
            assertThat(origin.getValue()).isEqualTo(GameOrigin.LOGGED);
            assertThat(after.getValue()).isEqualTo(NOW.minus(Duration.ofHours(1)));
        }
    }

    private void assertRefused(LogGameRequest request, Class<? extends RuntimeException> refusal) {
        assertThatThrownBy(() -> service.logGame(request, caller)).isInstanceOf(refusal);
        verify(gameRepository, never()).saveAndFlush(any());
    }

    private List<TeamInstance> savedTeams() {
        ArgumentCaptor<TeamInstance> teams = ArgumentCaptor.forClass(TeamInstance.class);
        verify(teamInstanceRepository, times(2)).save(teams.capture());
        return teams.getAllValues();
    }

    private static LogGameRequest request(
            GameMetadataRequest metadata, LogGameSideRequest one, LogGameSideRequest two) {
        return requestWithLocation(metadata, null, one, two);
    }

    private static LogGameRequest requestWithLocation(
            GameMetadataRequest metadata, Location location, LogGameSideRequest one, LogGameSideRequest two) {
        SportType sportType = metadata instanceof TennisGameMetadataRequest ? SportType.TENNIS : SportType.BASKETBALL;
        return new LogGameRequest(
                REQUEST_ID,
                sportType,
                metadata,
                YESTERDAY_IN_CHICAGO,
                List.of(one, two),
                "Sunday hit",
                location,
                GameVisibility.PRIVATE);
    }

    private static LogGameSideRequest side(String name, GamePlayerRequest... players) {
        return new LogGameSideRequest(name, new ArrayList<>(List.of(players)), null);
    }

    private static LogGameSideRequest scored(LogGameSideRequest side, ParticipantMetadataInputGraphQLDto score) {
        return new LogGameSideRequest(side.name(), side.players(), score);
    }

    private static GamePlayerRequest me() {
        return new GamePlayerRequest(CALLER_ID, null, null);
    }

    private static GamePlayerRequest guest(String name) {
        return new GamePlayerRequest(null, null, name);
    }

    private static ParticipantMetadataInputGraphQLDto basketballScore(int score) {
        return new ParticipantMetadataInputGraphQLDto(
                null, new BasketballParticipantMetadataInputGraphQLDto(score), null, null, null, null);
    }

    private static ParticipantMetadataInputGraphQLDto tennisScore(int setsWon) {
        return new ParticipantMetadataInputGraphQLDto(
                null,
                null,
                new TennisParticipantMetadataInputGraphQLDto(
                        setsWon, List.of(new TennisSetScoreInputGraphQLDto(6, null))),
                null,
                null,
                null);
    }

    private static Object metadataEntityFor(GameMetadataRequest request) {
        return switch (request) {
            case TennisGameMetadataRequest tennis -> {
                TennisGameMetadata metadata = new TennisGameMetadata();
                metadata.setFormat(tennis.format());
                yield metadata;
            }
            case BasketballGameMetadataRequest basketball -> {
                BasketballGameMetadata metadata = new BasketballGameMetadata();
                metadata.setFormat(basketball.format());
                yield metadata;
            }
            default -> throw new IllegalArgumentException("not stubbed");
        };
    }
}
