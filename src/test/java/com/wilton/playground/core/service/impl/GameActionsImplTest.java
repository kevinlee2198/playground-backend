package com.wilton.playground.core.service.impl;

import static com.wilton.playground.core.service.GameParentLocks.locked;
import static com.wilton.playground.core.service.GameParentLocks.lockedReadOnly;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.google.protobuf.Value;
import com.wilton.playground.common.exception.GameNotFoundException;
import com.wilton.playground.common.exception.GameReadOnlyException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.domain.AudienceOfGame;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameOrigin;
import com.wilton.playground.core.domain.GameResult;
import com.wilton.playground.core.domain.LeagueOfGame;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.domain.sport.BasketballGameMetadata;
import com.wilton.playground.core.domain.sport.TennisFormat;
import com.wilton.playground.core.domain.sport.TennisGameMetadata;
import com.wilton.playground.core.repository.AthletePlaceRow;
import com.wilton.playground.core.repository.GameAthleteRepository;
import com.wilton.playground.core.repository.GameChangeRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GameResultRepository;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.repository.SideIdRow;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.GameAction;
import com.wilton.playground.core.service.GameAthleteAction;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameOwnershipResolver.GameOwnership;
import com.wilton.playground.core.service.GameParentLocks;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameSideAction;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.GameWriteGate.GameParentLock;
import com.wilton.playground.core.service.LockedGame;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.security.access.AccessDeniedException;

class GameActionsImplTest {

    private static final Long VIEWER_ID = 7L;
    private static final Long OWNER_ID = 1L;
    private static final Long GAME_ID = 100L;
    private static final Long OTHER_GAME_ID = 101L;
    private static final Long TEAM_ID = 10L;
    private static final Long OTHER_TEAM_ID = 11L;

    @Mock
    private GameRepository gameRepository;

    @Mock
    private GameSideRepository gameSideRepository;

    @Mock
    private GameAthleteRepository gameAthleteRepository;

    @Mock
    private GameMetadataService gameMetadataService;

    @Mock
    private GameOwnershipResolver gameOwnershipResolver;

    @Mock
    private GameResultRepository gameResultRepository;

    @Mock
    private GameWriteGate gameWriteGate;

    @Mock
    private GamePermissionPrincipals gamePermissionPrincipals;

    @Mock
    private PermissionService permissionService;

    @Mock
    private SelfJoinAcrossABlock selfJoinAcrossABlock;

    @Mock
    private GameChangeRepository gameChangeRepository;

    private final Map<Long, Game> gamesById = new HashMap<>();
    private final Map<Long, List<SideIdRow>> sides = new HashMap<>();
    private final Map<Long, List<AthletePlaceRow>> athletes = new HashMap<>();
    private final Set<PlaygroundResourceAction> denied = new HashSet<>();
    private final List<PermissionActionsOnResource> asked = new ArrayList<>();
    private final PlaygroundPrincipal viewer = TestConstants.principal(VIEWER_ID);

    private GameActionsImpl gameActions;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        gameActions = new GameActionsImpl(
                gameRepository,
                gameSideRepository,
                gameAthleteRepository,
                new GameSides(gameSideRepository, gameAthleteRepository, gameMetadataService),
                gameOwnershipResolver,
                gameResultRepository,
                gameWriteGate,
                gamePermissionPrincipals,
                permissionService,
                selfJoinAcrossABlock,
                new GameChanges(gameChangeRepository));
        when(gameRepository.findAllById(any())).thenAnswer(invocation -> {
            Iterable<Long> ids = invocation.getArgument(0);
            return StreamSupport.stream(ids.spliterator(), false)
                    .filter(gamesById::containsKey)
                    .map(gamesById::get)
                    .toList();
        });
        when(gameSideRepository.findIdRowsByGameIdIn(any())).thenAnswer(invocation -> rowsOf(sides, invocation));
        when(gameAthleteRepository.findPlaceRowsByGameIdIn(any()))
                .thenAnswer(invocation -> rowsOf(athletes, invocation));
        BasketballGameMetadata metadata = new BasketballGameMetadata();
        metadata.setFormat(BasketballFormat.FIVE_ON_FIVE);
        when(gameMetadataService.getGameMetadata(any(Game.class))).thenReturn(metadata);
        when(gameOwnershipResolver.resolve(anyLong())).thenReturn(new GameOwnership(OWNER_ID, List.of()));
        PermissionPrincipal signedIn = PermissionPrincipal.builder()
                .id(VIEWER_ID.toString())
                .roles(Set.of("user"))
                .attributes(Map.of())
                .build();
        when(gamePermissionPrincipals.build(any())).thenReturn(signedIn);
        when(gamePermissionPrincipals.buildWithLeagueTeams(any())).thenReturn(signedIn);
        when(permissionService.hasPermission(any(PermissionPrincipal.class), anyList()))
                .thenAnswer(invocation -> {
                    List<PermissionActionsOnResource> requests = invocation.getArgument(1);
                    asked.addAll(requests);
                    Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> answers = new HashMap<>();
                    for (PermissionActionsOnResource request : requests) {
                        answers.put(
                                request.getResource(),
                                request.getResourceActions().stream()
                                        .collect(Collectors.toMap(
                                                action -> action, action -> !denied.contains(action))));
                    }
                    return answers;
                });
    }

    @Test
    void manyQuestions_oneCall() {
        game(GAME_ID, GameStatus.SCHEDULED, row(TEAM_ID, null), row(OTHER_TEAM_ID, null));
        game(OTHER_GAME_ID, GameStatus.IN_PROGRESS);
        Set<GameQuestion> questions = Stream.concat(
                        Stream.of(GAME_ID, OTHER_GAME_ID)
                                .flatMap(gameId -> Stream.of(GameAction.values())
                                        .map(action -> GameQuestion.ofGame(gameId, action))),
                        Stream.of(joinTeam(TEAM_ID), joinTeam(OTHER_TEAM_ID)))
                .collect(Collectors.toSet());

        Map<GameQuestion, Boolean> answers = gameActions.can(questions, viewer);

        assertThat(answers).containsOnlyKeys(questions);
        verify(permissionService, times(1)).hasPermission(any(PermissionPrincipal.class), anyList());
        verify(gameSideRepository, times(1)).findIdRowsByGameIdIn(any());
        verify(gameAthleteRepository, times(1)).findPlaceRowsByGameIdIn(any());
    }

    @Test
    void whetherAGameEverCounted_isReadOnceForAllAddedLeagueGames_andForNoOther() {
        game(GAME_ID, GameStatus.COMPLETE);
        game(OTHER_GAME_ID, GameStatus.COMPLETE);
        Set<GameQuestion> questions = Set.of(
                GameQuestion.ofGame(GAME_ID, GameAction.DELETE), GameQuestion.ofGame(OTHER_GAME_ID, GameAction.DELETE));
        gamesById.get(GAME_ID).setOrigin(GameOrigin.LOGGED);
        gamesById.get(OTHER_GAME_ID).setSeasonId(5L);

        gameActions.can(questions, viewer.withEmptyAttributes());
        verifyNoInteractions(gameChangeRepository);

        gamesById.get(GAME_ID).setSeasonId(5L);
        gamesById.get(OTHER_GAME_ID).setOrigin(GameOrigin.LOGGED);
        gameActions.can(questions, viewer.withEmptyAttributes());
        verify(gameChangeRepository, times(1))
                .findGameIdsWithActionIn(eq(Set.of(GAME_ID, OTHER_GAME_ID)), anyCollection());
    }

    @Test
    void aVisitor_isAskedAboutLikeSomebodyWithoutAPlace() {
        game(GAME_ID, GameStatus.SCHEDULED, row(TEAM_ID, 8L));
        gamesById.get(GAME_ID).setStartDate(Instant.now().plus(2, ChronoUnit.DAYS));
        GameQuestion answer = GameQuestion.ofGame(GAME_ID, GameAction.ANSWER);

        assertThat(gameActions.can(Set.of(answer), null)).containsEntry(answer, true);
        verify(gamePermissionPrincipals).build(null);
        denied.add(PlaygroundResourceAction.ANSWER);
        assertThat(gameActions.can(Set.of(answer), null)).containsEntry(answer, false);
    }

    @Test
    void aSecondCall_loadsAGameAgainOnlyWhenItsRevisionWentUp() {
        game(GAME_ID, GameStatus.SCHEDULED, row(TEAM_ID, null));
        answers(GameAction.UPDATE);

        assertThat(gameActions.can(Set.of(joinTeam(TEAM_ID)), viewer)).containsEntry(joinTeam(TEAM_ID), true);
        verify(gameSideRepository, times(1)).findIdRowsByGameIdIn(Set.of(GAME_ID));
        verify(gameOwnershipResolver, times(1)).resolve(GAME_ID);

        game(GAME_ID, GameStatus.SCHEDULED, row(TEAM_ID, null), row(OTHER_TEAM_ID, null));
        gamesById.get(GAME_ID).setRevision(1);
        assertThat(gameActions.can(Set.of(joinTeam(OTHER_TEAM_ID)), viewer))
                .containsEntry(joinTeam(OTHER_TEAM_ID), true);
        verify(gameOwnershipResolver, times(2)).resolve(GAME_ID);
    }

    @Test
    void anotherRequest_loadsAgain() {
        game(GAME_ID, GameStatus.SCHEDULED);
        GameQuestion update = GameQuestion.ofGame(GAME_ID, GameAction.UPDATE);

        gameActions.can(Set.of(update), viewer);
        gameActions.can(Set.of(update), viewer.withEmptyAttributes());

        verify(gameSideRepository, times(2)).findIdRowsByGameIdIn(Set.of(GAME_ID));
    }

    @Test
    void everyRequestOfOneCall_hasItsOwnResourceId() {
        game(GAME_ID, GameStatus.IN_PROGRESS, row(TEAM_ID, VIEWER_ID));
        game(OTHER_GAME_ID, GameStatus.IN_PROGRESS, row(OTHER_TEAM_ID, null), row(12L, null));

        gameActions.can(
                Set.of(
                        GameQuestion.ofGame(GAME_ID, GameAction.ENTER_STATS),
                        GameQuestion.ofGame(GAME_ID, GameAction.ENTER_OWN_STATS),
                        GameQuestion.ofGame(OTHER_GAME_ID, GameAction.ENTER_STATS),
                        GameQuestion.ofSide(OTHER_GAME_ID, OTHER_TEAM_ID, GameSideAction.JOIN),
                        GameQuestion.ofSide(OTHER_GAME_ID, 12L, GameSideAction.JOIN)),
                viewer);

        assertThat(asked)
                .hasSize(5)
                .extracting(request -> request.getResource().getId())
                .doesNotHaveDuplicates();
    }

    @Test
    void eachAnswer_followsItsOwnPolicyAnswer() {
        game(GAME_ID, GameStatus.SCHEDULED);
        denied.add(PlaygroundResourceAction.DELETE);

        assertThat(answers(GameAction.UPDATE, GameAction.DELETE))
                .containsExactlyInAnyOrderEntriesOf(Map.of(GameAction.UPDATE, true, GameAction.DELETE, false));
    }

    @Test
    void onceThePlaceIsClosed_onlySomeoneInvolvedJoins_askedInTheSameCall() {
        game(GAME_ID, GameStatus.COMPLETE, row(TEAM_ID, 8L));
        denied.add(PlaygroundResourceAction.READ_WHOLE_PLACE);

        assertThat(gameActions.can(Set.of(joinTeam(TEAM_ID)), viewer)).containsEntry(joinTeam(TEAM_ID), false);
        verify(permissionService, times(1)).hasPermission(any(PermissionPrincipal.class), anyList());

        denied.clear();
        assertThat(gameActions.can(Set.of(joinTeam(TEAM_ID)), viewer)).containsEntry(joinTeam(TEAM_ID), true);
    }

    @Test
    void nothingPossible_noCall() {
        game(GAME_ID, GameStatus.COMPLETE, row(TEAM_ID, OWNER_ID));
        when(gameResultRepository.findAllByIdIn(Set.of(GAME_ID))).thenReturn(List.of(confirmed(GAME_ID)));

        assertThat(answers(
                        GameAction.START,
                        GameAction.END,
                        GameAction.INVITE,
                        GameAction.LEAVE,
                        GameAction.ENTER_OWN_STATS))
                .hasSize(5)
                .doesNotContainValue(true);
        assertThat(gameActions.can(Set.of(joinTeam(TEAM_ID)), viewer))
                .containsExactly(Map.entry(joinTeam(TEAM_ID), false));
        verifyNoInteractions(permissionService, gameOwnershipResolver);
    }

    @Test
    void archived_onlyEditorsAndMedia_reachThePolicy() {
        game(GAME_ID, GameStatus.COMPLETE);
        archive(GAME_ID);

        assertThat(answers(
                        GameAction.UPDATE,
                        GameAction.DELETE,
                        GameAction.ENTER_STATS,
                        GameAction.MANAGE_EDITORS,
                        GameAction.ADD_MEDIA))
                .containsExactlyInAnyOrderEntriesOf(Map.of(
                        GameAction.UPDATE, false,
                        GameAction.DELETE, false,
                        GameAction.ENTER_STATS, false,
                        GameAction.MANAGE_EDITORS, true,
                        GameAction.ADD_MEDIA, true));
        assertThat(asked).hasSize(2);
    }

    @Test
    void archived_aCancelledGameMayBeDeleted_oneThatIsOverNot() {
        game(GAME_ID, GameStatus.CANCELLED);
        game(OTHER_GAME_ID, GameStatus.COMPLETE);
        archive(GAME_ID, OTHER_GAME_ID);
        GameQuestion cancelled = GameQuestion.ofGame(GAME_ID, GameAction.DELETE);
        GameQuestion over = GameQuestion.ofGame(OTHER_GAME_ID, GameAction.DELETE);

        assertThat(gameActions.can(Set.of(cancelled, over), viewer))
                .containsExactlyInAnyOrderEntriesOf(Map.of(cancelled, true, over, false));
    }

    @Test
    void archived_onlyThatGameIsFrozen() {
        game(GAME_ID, GameStatus.SCHEDULED);
        game(OTHER_GAME_ID, GameStatus.SCHEDULED);
        archive(OTHER_GAME_ID);
        GameQuestion open = GameQuestion.ofGame(GAME_ID, GameAction.UPDATE);
        GameQuestion frozen = GameQuestion.ofGame(OTHER_GAME_ID, GameAction.UPDATE);

        assertThat(gameActions.can(Set.of(open, frozen), viewer))
                .containsExactlyInAnyOrderEntriesOf(Map.of(open, true, frozen, false));
    }

    @Test
    void blocks_areReadOnlyForAnAllowedJoin() {
        game(GAME_ID, GameStatus.SCHEDULED, row(TEAM_ID, null), row(OTHER_TEAM_ID, null));
        denied.add(PlaygroundResourceAction.ADD_USER);

        assertThat(gameActions.can(Set.of(joinTeam(TEAM_ID), GameQuestion.ofGame(GAME_ID, GameAction.UPDATE)), viewer))
                .containsEntry(joinTeam(TEAM_ID), false);
        verifyNoInteractions(selfJoinAcrossABlock);

        denied.clear();
        assertThat(gameActions.can(Set.of(joinTeam(TEAM_ID), joinTeam(OTHER_TEAM_ID)), viewer))
                .doesNotContainValue(false);
        verify(selfJoinAcrossABlock, times(1)).stops(any(), any(), eq(viewer));
    }

    @Test
    void aBlock_stopsJoiningEveryTeam_andNothingElse() {
        game(GAME_ID, GameStatus.SCHEDULED, row(TEAM_ID, null), row(OTHER_TEAM_ID, null));
        when(selfJoinAcrossABlock.stops(any(), any(), eq(viewer))).thenReturn(true);
        GameQuestion update = GameQuestion.ofGame(GAME_ID, GameAction.UPDATE);

        assertThat(gameActions.can(Set.of(joinTeam(TEAM_ID), joinTeam(OTHER_TEAM_ID), update), viewer))
                .containsExactlyInAnyOrderEntriesOf(
                        Map.of(joinTeam(TEAM_ID), false, joinTeam(OTHER_TEAM_ID), false, update, true));
    }

    @Test
    void aMissingGameOrTeam_isAnsweredFalse() {
        game(GAME_ID, GameStatus.SCHEDULED, row(TEAM_ID, null));
        GameQuestion missingGame = GameQuestion.ofGame(999L, GameAction.UPDATE);
        GameQuestion missingTeam = GameQuestion.ofSide(GAME_ID, 998L, GameSideAction.JOIN);

        assertThat(gameActions.can(Set.of(missingGame, missingTeam), viewer))
                .containsExactlyInAnyOrderEntriesOf(Map.of(missingGame, false, missingTeam, false));
        verifyNoInteractions(permissionService);
    }

    @Test
    void whoSentTheResultThatWaits_isToldToThePolicy() {
        game(GAME_ID, GameStatus.COMPLETE);
        LeagueOfGame.setLeagueId(gamesById.get(GAME_ID), 20L);
        when(gameResultRepository.findAllByIdIn(Set.of(GAME_ID))).thenReturn(List.of(sentBy(8L)));

        assertThat(answers(GameAction.CONFIRM_RESULT)).containsEntry(GameAction.CONFIRM_RESULT, true);

        assertThat(told("game_result")).containsEntry("reported_by_id", "8");
    }

    @Test
    void whatIsStoredAboutTheGame_decidesWhatIsPossible() {
        game(GAME_ID, GameStatus.COMPLETE, row(TEAM_ID, 8L), row(TEAM_ID, 9L), row(OTHER_TEAM_ID, 12L));
        TennisGameMetadata doubles = new TennisGameMetadata();
        doubles.setFormat(TennisFormat.DOUBLES);
        when(gameMetadataService.getGameMetadata(gamesById.get(GAME_ID))).thenReturn(doubles);
        game(OTHER_GAME_ID, GameStatus.COMPLETE, row(13L, VIEWER_ID));
        gamesById.get(OTHER_GAME_ID).setResultRecordedAt(Instant.EPOCH);
        GameQuestion finalizeLogged = GameQuestion.ofGame(OTHER_GAME_ID, GameAction.FINALIZE_RESULTS);
        GameQuestion leaveAsSinglesAthlete = GameQuestion.ofGame(OTHER_GAME_ID, GameAction.LEAVE);

        assertThat(gameActions.can(
                        Set.of(joinTeam(TEAM_ID), joinTeam(OTHER_TEAM_ID), finalizeLogged, leaveAsSinglesAthlete),
                        viewer))
                .containsExactlyInAnyOrderEntriesOf(Map.of(
                        joinTeam(TEAM_ID),
                        false,
                        joinTeam(OTHER_TEAM_ID),
                        true,
                        finalizeLogged,
                        false,
                        leaveAsSinglesAthlete,
                        true));
    }

    static Stream<Arguments> gamesBeforeAndAfterTheirStart() {
        return Stream.of(GameStatus.values())
                .flatMap(status -> Stream.of(Duration.ofDays(1), Duration.ofMinutes(-1))
                        .map(untilTheStart -> Arguments.of(status, untilTheStart)));
    }

    @ParameterizedTest(name = "{0}, starting in {1}")
    @MethodSource("gamesBeforeAndAfterTheirStart")
    void anAthlete_leavesAGameThatIsNotAhead_andOneOfALeagueOnlyWhenCancelled(
            GameStatus status, Duration untilTheStart) {
        boolean ahead = status == GameStatus.SCHEDULED && untilTheStart.isPositive();
        for (Long gameId : List.of(GAME_ID, OTHER_GAME_ID)) {
            game(gameId, status, row(TEAM_ID, VIEWER_ID));
            gamesById.get(gameId).setStartDate(Instant.now().plus(untilTheStart));
        }
        LeagueOfGame.setLeagueId(gamesById.get(GAME_ID), 20L);
        GameQuestion leagueGame = GameQuestion.ofGame(GAME_ID, GameAction.LEAVE);
        GameQuestion withoutALeague = GameQuestion.ofGame(OTHER_GAME_ID, GameAction.LEAVE);

        assertThat(gameActions.can(Set.of(leagueGame, withoutALeague), viewer))
                .containsExactlyInAnyOrderEntriesOf(
                        Map.of(leagueGame, status == GameStatus.CANCELLED, withoutALeague, !ahead));
    }

    @Test
    void thePolicyIsToldWhoRunsTheGame_whoPlays_andWhoHasAPlace() {
        game(GAME_ID, GameStatus.IN_PROGRESS, row(TEAM_ID, 8L));
        LeagueOfGame.setLeagueId(gamesById.get(GAME_ID), 20L);
        gamesById.get(GAME_ID).setGroupId(21L);
        when(gameOwnershipResolver.resolve(GAME_ID)).thenReturn(new GameOwnership(OWNER_ID, List.of(2L)));

        gameActions.can(
                Set.of(
                        GameQuestion.ofGame(GAME_ID, GameAction.UPDATE),
                        GameQuestion.ofGame(GAME_ID, GameAction.ENTER_STATS),
                        GameQuestion.ofGame(GAME_ID, GameAction.ADD_MEDIA),
                        joinTeam(TEAM_ID)),
                viewer);

        assertThat(told("game"))
                .containsEntry("game_owner_id", "1")
                .containsEntry("game_editor_ids", "2")
                .containsEntry("game_league_id", "20")
                .containsEntry("game_group_id", "21");
        assertThat(told("athlete_stats"))
                .containsEntry("game_owner_id", "1")
                .containsEntry("game_editor_ids", "2")
                .containsEntry("game_participant_ids", "8")
                .containsEntry("game_league_id", "20")
                .containsEntry("game_group_id", "21");
        assertThat(told("game_media"))
                .containsEntry("game_owner_id", "1")
                .containsEntry("game_editor_ids", "2")
                .containsEntry("game_participant_ids", "8");
        assertThat(told("game_side"))
                .containsEntry("game_owner_id", "1")
                .containsEntry("game_editor_ids", "2")
                .containsEntry("game_place_user_ids", "8")
                .containsEntry("game_league_id", "20")
                .containsEntry("game_group_id", "21");
    }

    @Nested
    class Require {

        private final GameQuestion start = GameQuestion.ofGame(GAME_ID, GameAction.START);
        private final GameQuestion update = GameQuestion.ofGame(GAME_ID, GameAction.UPDATE);

        @Test
        void refusesByPolicyFirst_thenByTheArchive_thenByTheState() {
            game(GAME_ID, GameStatus.IN_PROGRESS);
            denied.add(PlaygroundResourceAction.START);

            assertThatThrownBy(() -> require(archived(), start)).isInstanceOf(AccessDeniedException.class);

            denied.clear();
            assertThatThrownBy(() -> require(archived(), start)).isInstanceOf(GameReadOnlyException.class);
            assertThatThrownBy(() -> require(open(), start)).isInstanceOf(WrongStateException.class);
        }

        @Test
        void oneAllowedQuestion_isEnough() {
            game(GAME_ID, GameStatus.IN_PROGRESS);
            denied.add(PlaygroundResourceAction.DELETE);

            assertThatCode(() -> require(open(), GameQuestion.ofGame(GAME_ID, GameAction.DELETE), start, update))
                    .doesNotThrowAnyException();
        }

        @Test
        void questionsThatEachFailAnotherCheck_areNotEnough() {
            game(GAME_ID, GameStatus.IN_PROGRESS);
            denied.add(PlaygroundResourceAction.UPDATE);

            assertThatThrownBy(() -> require(open(), start, update)).isInstanceOf(WrongStateException.class);
        }

        @Test
        void archived_aCancelledGameMayBeDeleted_oneThatIsOverNot() {
            GameQuestion delete = GameQuestion.ofGame(GAME_ID, GameAction.DELETE);

            game(GAME_ID, GameStatus.CANCELLED);
            assertThatCode(() -> require(archived(), delete)).doesNotThrowAnyException();

            game(GAME_ID, GameStatus.COMPLETE);
            assertThatThrownBy(() -> require(archived(), delete)).isInstanceOf(GameReadOnlyException.class);
        }

        @Test
        void readsTheLockedGameAndTheParentLock_neverTheLoaderOrTheGate() {
            game(GAME_ID, GameStatus.SCHEDULED);
            Game started = basketballGame(GAME_ID, GameStatus.IN_PROGRESS);

            assertThatThrownBy(() -> gameActions.require(Set.of(start), locked(started), viewer))
                    .isInstanceOf(WrongStateException.class);
            verifyNoInteractions(gameRepository, gameWriteGate);
        }

        @Test
        void eachOfSeveral_isAnsweredFromTheGameLockedForSharing_andAllMustBeAllowed() {
            game(GAME_ID, GameStatus.IN_PROGRESS, row(TEAM_ID, VIEWER_ID), row(TEAM_ID, OWNER_ID));
            Game started = gamesById.get(GAME_ID);
            GameParentLock writable = GameParentLocks.parentLock(Set.of(), started);
            GameParentLock readOnly = GameParentLocks.parentLock(Set.of(GAME_ID), started);
            GameQuestion viewers = enterStatsFor(placeOf(VIEWER_ID));
            GameQuestion owners = enterStatsFor(placeOf(OWNER_ID));
            GameQuestion nobodys = enterStatsFor(1L);

            assertThatCode(() -> gameActions.requireEach(Set.of(viewers, owners), started, writable, viewer))
                    .doesNotThrowAnyException();
            assertThatThrownBy(() -> gameActions.requireEach(Set.of(viewers, nobodys), started, writable, viewer))
                    .isInstanceOf(WrongStateException.class);
            assertThatThrownBy(() -> gameActions.requireEach(Set.of(viewers, owners), started, readOnly, viewer))
                    .isInstanceOf(GameReadOnlyException.class);

            denied.add(PlaygroundResourceAction.UPDATE);
            assertThatThrownBy(() -> gameActions.requireEach(Set.of(viewers, update), started, writable, viewer))
                    .isInstanceOf(AccessDeniedException.class);
            verifyNoInteractions(gameRepository, gameWriteGate);
        }

        private static GameQuestion enterStatsFor(Long placeId) {
            return GameQuestion.ofAthlete(GAME_ID, placeId, GameAthleteAction.ENTER_STATS);
        }

        @Test
        void whoSentTheResultThatWaits_isToldToThePolicy() {
            game(GAME_ID, GameStatus.COMPLETE);
            LeagueOfGame.setLeagueId(gamesById.get(GAME_ID), 20L);
            when(gameResultRepository.findAllByIdIn(Set.of(GAME_ID))).thenReturn(List.of(sentBy(8L)));

            require(open(), GameQuestion.ofGame(GAME_ID, GameAction.CONFIRM_RESULT));

            assertThat(told("game_result")).containsEntry("reported_by_id", "8");
        }

        @Test
        void aBlock_stopsJoining() {
            game(GAME_ID, GameStatus.SCHEDULED, row(TEAM_ID, null));
            when(selfJoinAcrossABlock.stops(any(), any(), eq(viewer))).thenReturn(true);

            assertThatThrownBy(() -> require(open(), joinTeam(TEAM_ID))).isInstanceOf(WrongStateException.class);
        }

        private void require(LockedGame lockedGame, GameQuestion... anyOf) {
            gameActions.require(Set.of(anyOf), lockedGame, viewer);
        }

        private LockedGame open() {
            return locked(gamesById.get(GAME_ID));
        }

        private LockedGame archived() {
            return lockedReadOnly(gamesById.get(GAME_ID));
        }
    }

    @Nested
    class RequireReporterBeforeTheLock {

        @Test
        void asksWithTheTeamsOfTheCaller_andLoadsNoGame() {
            when(gameRepository.findLeagueIdById(GAME_ID)).thenReturn(Optional.of(20L));
            when(gameSideRepository.findLeagueTeamIdsByGameId(GAME_ID)).thenReturn(List.of(60L, 61L));

            gameActions.requireReporterBeforeTheLock(GAME_ID, viewer);

            assertThat(told("game_result"))
                    .containsEntry("game_league_id", "20")
                    .containsEntry("side_league_team_ids", "60,61");
            verify(gamePermissionPrincipals).buildWithLeagueTeams(viewer);
            verify(gameRepository, never()).findAllById(any());

            denied.add(PlaygroundResourceAction.REPORT);
            assertThatThrownBy(() -> gameActions.requireReporterBeforeTheLock(GAME_ID, viewer))
                    .isInstanceOf(AccessDeniedException.class);
        }

        @Test
        void aGameOfNoLeague_isNotFound() {
            when(gameRepository.findLeagueIdById(GAME_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> gameActions.requireReporterBeforeTheLock(GAME_ID, viewer))
                    .isInstanceOf(GameNotFoundException.class);
        }
    }

    @Nested
    class RequireWithoutAParentLock {

        private final GameQuestion enterStats = GameQuestion.ofGame(GAME_ID, GameAction.ENTER_STATS);
        private final GameQuestion addMedia = GameQuestion.ofGame(GAME_ID, GameAction.ADD_MEDIA);

        @Test
        void anActionThatAnArchiveRefuses_isNotTaken() {
            game(GAME_ID, GameStatus.COMPLETE);
            when(gameResultRepository.findAllByIdIn(Set.of(GAME_ID))).thenReturn(List.of(confirmed(GAME_ID)));

            assertThatThrownBy(() -> require(enterStats)).isInstanceOf(IllegalArgumentException.class);
            assertThatCode(() -> require(addMedia)).doesNotThrowAnyException();
        }

        @Test
        void decidesOnTheGivenGame_neverOnTheLoader() {
            game(GAME_ID, GameStatus.IN_PROGRESS);
            Game given = basketballGame(GAME_ID, GameStatus.SCHEDULED);

            assertThatThrownBy(() -> gameActions.require(addMedia, given, viewer))
                    .isInstanceOf(WrongStateException.class);
            verifyNoInteractions(gameRepository);
        }

        private void require(GameQuestion question) {
            gameActions.require(question, gamesById.get(GAME_ID), viewer);
        }
    }

    private Map<String, String> told(String kind) {
        PermissionResource resource = asked.stream()
                .map(PermissionActionsOnResource::getResource)
                .filter(candidate -> candidate.getKind().equals(kind))
                .findFirst()
                .orElseThrow();
        return resource.getAttributes().entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, attribute -> {
            Value value = attribute.getValue().getAttributeValue().toValue();
            return value.hasListValue()
                    ? value.getListValue().getValuesList().stream()
                            .map(Value::getStringValue)
                            .collect(Collectors.joining(","))
                    : value.getStringValue();
        }));
    }

    private Map<GameAction, Boolean> answers(GameAction... actions) {
        Set<GameQuestion> questions = Stream.of(actions)
                .map(action -> GameQuestion.ofGame(GAME_ID, action))
                .collect(Collectors.toSet());
        Map<GameQuestion, Boolean> answers = gameActions.can(questions, viewer);
        return Stream.of(actions)
                .collect(Collectors.toMap(
                        Function.identity(), action -> answers.get(GameQuestion.ofGame(GAME_ID, action))));
    }

    private void game(Long id, GameStatus status, RosterRow... rosterRows) {
        Game game = basketballGame(id, status);
        game.setStartDate(Instant.now());
        gamesById.put(id, game);
        sides.put(
                id,
                Stream.of(rosterRows)
                        .map(row -> new SideIdRow(id, row.sideId(), null))
                        .distinct()
                        .toList());
        athletes.put(
                id,
                Stream.of(rosterRows)
                        .filter(row -> row.userId() != null)
                        .map(row -> new AthletePlaceRow(
                                placeOf(row.userId()), id, row.sideId(), row.userId(), null, true, null))
                        .toList());
    }

    private static <T> List<T> rowsOf(Map<Long, List<T>> rowsByGame, InvocationOnMock invocation) {
        Collection<Long> gameIds = invocation.getArgument(0);
        return gameIds.stream()
                .flatMap(gameId -> rowsByGame.getOrDefault(gameId, List.of()).stream())
                .toList();
    }

    private void archive(Long... gameIds) {
        when(gameWriteGate.readOnlyGameIds(anyCollection())).thenReturn(Set.of(gameIds));
    }

    private static GameResult sentBy(Long userId) {
        GameResult result = new GameResult(GAME_ID);
        result.report(userId, TEAM_ID, Instant.now());
        return result;
    }

    private static GameResult confirmed(Long gameId) {
        GameResult result = new GameResult(gameId);
        result.confirm(OWNER_ID, Instant.now());
        return result;
    }

    private static GameQuestion joinTeam(Long teamId) {
        return GameQuestion.ofSide(GAME_ID, teamId, GameSideAction.JOIN);
    }

    private static Long placeOf(Long userId) {
        return 1000 + userId;
    }

    private static RosterRow row(Long sideId, Long userId) {
        return new RosterRow(sideId, userId);
    }

    private static Game basketballGame(Long id, GameStatus status) {
        Game game = TestConstants.game(id, SportType.BASKETBALL, status);
        AudienceOfGame.setAudience(game, game.getVisibility());
        return game;
    }

    private record RosterRow(Long sideId, Long userId) {}
}
