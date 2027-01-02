package com.wilton.playground.core.service.impl;

import static java.util.Map.entry;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.domain.GameAnswer;
import com.wilton.playground.core.domain.GameResult;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.domain.StatedResult;
import com.wilton.playground.core.repository.AthletePlaceRow;
import com.wilton.playground.core.service.GameAction;
import com.wilton.playground.core.service.GameAthleteAction;
import com.wilton.playground.core.service.GameOwnershipResolver.GameOwnership;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameSideAction;
import com.wilton.playground.core.service.GameWriteGate;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

class GameRulesTest {

    private static final Long GAME_ID = 100L;
    private static final Long TEAM_ID = 10L;
    private static final Long OTHER_TEAM_ID = 11L;
    private static final Long OWNER_ID = 1L;
    private static final Long VIEWER_ID = 7L;
    private static final Long OTHER_ATHLETE_ID = 8L;
    private static final Long PLACE_ID = 500L;
    private static final GameQuestion ENTERING_FOR_THE_ATHLETE =
            GameQuestion.ofAthlete(GAME_ID, PLACE_ID, GameAthleteAction.ENTER_STATS);

    private static final Set<GameStatus> EVERY_STATUS = EnumSet.allOf(GameStatus.class);
    private static final Set<GameStatus> NOT_CALLED_OFF =
            EnumSet.of(GameStatus.SCHEDULED, GameStatus.IN_PROGRESS, GameStatus.COMPLETE);
    private static final Set<GameStatus> PLAYED = EnumSet.of(GameStatus.IN_PROGRESS, GameStatus.COMPLETE);
    private static final Set<GameAction> LEAGUE_RESULT_ACTIONS = EnumSet.of(
            GameAction.REPORT_RESULT,
            GameAction.SETTLE_RESULT,
            GameAction.CONFIRM_RESULT,
            GameAction.DISPUTE_RESULT,
            GameAction.WITHDRAW_RESULT,
            GameAction.REOPEN_RESULT,
            GameAction.FORFEIT,
            GameAction.REPORT_CANNOT_PLAY);
    private static final Set<GameStatus> OPEN_TO_JOIN = EnumSet.of(GameStatus.IN_PROGRESS, GameStatus.COMPLETE);

    private static final Map<GameAction, Set<GameStatus>> POSSIBLE_WHEN = Map.ofEntries(
            entry(GameAction.UPDATE, NOT_CALLED_OFF),
            entry(GameAction.SET_VISIBILITY, NOT_CALLED_OFF),
            entry(GameAction.CHANGE_GROUP, NOT_CALLED_OFF),
            entry(GameAction.DELETE, EVERY_STATUS),
            entry(GameAction.START, EnumSet.of(GameStatus.SCHEDULED)),
            entry(GameAction.END, EnumSet.of(GameStatus.IN_PROGRESS)),
            entry(GameAction.CANCEL, EnumSet.of(GameStatus.SCHEDULED)),
            entry(GameAction.RESUME, EnumSet.of(GameStatus.CANCELLED)),
            entry(GameAction.FINALIZE_RESULTS, EnumSet.of(GameStatus.COMPLETE)),
            entry(GameAction.UNFINALIZE_RESULTS, EVERY_STATUS),
            entry(GameAction.ENTER_RESULT, PLAYED),
            entry(GameAction.RECORD_WITHOUT_SCORE, PLAYED),
            entry(GameAction.REPORT_RESULT, PLAYED),
            entry(GameAction.SETTLE_RESULT, PLAYED),
            entry(GameAction.CONFIRM_RESULT, EVERY_STATUS),
            entry(GameAction.DISPUTE_RESULT, EVERY_STATUS),
            entry(GameAction.WITHDRAW_RESULT, EVERY_STATUS),
            entry(GameAction.REOPEN_RESULT, EVERY_STATUS),
            entry(GameAction.FORFEIT, EnumSet.complementOf(EnumSet.of(GameStatus.CANCELLED))),
            entry(GameAction.REPORT_CANNOT_PLAY, EnumSet.of(GameStatus.SCHEDULED)),
            entry(GameAction.MANAGE_EDITORS, EVERY_STATUS),
            entry(GameAction.INVITE, EnumSet.of(GameStatus.SCHEDULED, GameStatus.IN_PROGRESS)),
            entry(GameAction.ADD_PARTICIPANTS, NOT_CALLED_OFF),
            entry(GameAction.MANAGE_SIDES, NOT_CALLED_OFF),
            entry(GameAction.ADD_TEAM, NOT_CALLED_OFF),
            entry(GameAction.ENTER_STATS, EVERY_STATUS),
            entry(GameAction.ENTER_OWN_STATS, EVERY_STATUS),
            entry(GameAction.ADD_MEDIA, EnumSet.of(GameStatus.IN_PROGRESS, GameStatus.COMPLETE)),
            entry(GameAction.MODERATE_MEDIA, EVERY_STATUS),
            entry(GameAction.JOIN, OPEN_TO_JOIN),
            entry(GameAction.ANSWER, EnumSet.of(GameStatus.SCHEDULED)),
            entry(GameAction.BRING_GUEST, EnumSet.of(GameStatus.SCHEDULED)),
            entry(GameAction.LEAVE, EnumSet.complementOf(EnumSet.of(GameStatus.SCHEDULED))));

    private static final Set<GameAction> ONLY_FOR_AN_ATHLETE =
            EnumSet.of(GameAction.ENTER_OWN_STATS, GameAction.BRING_GUEST, GameAction.LEAVE);
    private static final Set<GameAction> NEVER_ON_A_LOGGED_GAME =
            EnumSet.of(GameAction.FINALIZE_RESULTS, GameAction.JOIN);
    private static final Set<GameAction> ALSO_WHEN_ARCHIVED =
            EnumSet.of(GameAction.MANAGE_EDITORS, GameAction.ADD_MEDIA, GameAction.MODERATE_MEDIA);

    @Nested
    @Tag("conventions")
    class Tables {

        @Test
        void everyActionOnAGame_hasARule() {
            assertThat(GameRules.GAME_RULES).containsOnlyKeys(GameAction.values());
        }

        @Test
        void everyActionOnASide_hasARule() {
            assertThat(GameRules.SIDE_RULES).containsOnlyKeys(GameSideAction.values());
        }

        @Test
        void everyActionOnAnAthlete_hasARule() {
            assertThat(GameRules.ATHLETE_RULES).containsOnlyKeys(GameAthleteAction.values());
        }
    }

    @Nested
    class PossibleNow {

        static Stream<Arguments> everyActionInEveryStatus() {
            return Stream.of(GameAction.values())
                    .flatMap(action -> Stream.of(GameStatus.values()).map(status -> Arguments.of(action, status)));
        }

        @ParameterizedTest
        @MethodSource("everyActionInEveryStatus")
        void onAGame_followsTheStatus(GameAction action, GameStatus status) {
            boolean expected = POSSIBLE_WHEN.get(action).contains(status);

            assertThat(possible(action, stateThatFits(action, status, false))).isEqualTo(expected);
            assertThat(possible(action, stateThatFits(action, status, true)))
                    .as("on a logged game")
                    .isEqualTo(expected && !NEVER_ON_A_LOGGED_GAME.contains(action));
        }

        @ParameterizedTest
        @EnumSource(GameStatus.class)
        void joiningATeam_followsTheStatus(GameStatus status) {
            Map<Long, Set<Long>> teams = Map.of(TEAM_ID, Set.of());

            assertThat(teamCanBeJoined(teamGame(status, false, null, teams))).isEqualTo(OPEN_TO_JOIN.contains(status));
            assertThat(teamCanBeJoined(teamGame(status, true, null, teams)))
                    .as("on a logged game")
                    .isFalse();
        }

        @ParameterizedTest
        @EnumSource(mode = EnumSource.Mode.EXCLUDE, names = "JOIN")
        void whenOnlyOthersPlay_theViewerCannotLeaveOrEnterTheirOwnStatistics(GameAction action) {
            GameStatus status = POSSIBLE_WHEN.get(action).iterator().next();
            GameState othersPlay = withWhatTheActionNeeds(
                    action, teamGame(status, false, null, Map.of(TEAM_ID, Set.of(OTHER_ATHLETE_ID))));

            assertThat(possible(action, othersPlay)).isEqualTo(!ONLY_FOR_AN_ATHLETE.contains(action));
        }

        @ParameterizedTest
        @EnumSource(
                value = GameAction.class,
                names = {"ENTER_OWN_STATS", "LEAVE"})
        void aSinglesAthlete_leavesAndEntersTheirOwnStatistics(GameAction action) {
            assertThat(possible(action, hasStarted(scheduledSinglesGame(OTHER_ATHLETE_ID, VIEWER_ID))))
                    .isTrue();
        }

        @Test
        void aLeaguesGame_isNotDeletedOnceItsResultIsSettled() {
            GameState game = ofALeague(teamGame(GameStatus.COMPLETE, false, null, Map.of()));

            assertThat(possible(GameAction.DELETE, game)).isTrue();
            assertThat(possible(GameAction.DELETE, withResult(game, reported())))
                    .isTrue();
            assertThat(possible(GameAction.DELETE, withResult(game, confirmed())))
                    .isFalse();
            assertThat(possible(GameAction.DELETE, withResult(game, forfeited())))
                    .isFalse();
        }

        @ParameterizedTest
        @CsvSource({"SCHEDULED, false", "CANCELLED, false", "IN_PROGRESS, true", "COMPLETE, true"})
        void aWeeklyGamesGame_isDeletedOnlyOnceItWasStarted(GameStatus status, boolean expected) {
            assertThat(possible(GameAction.DELETE, ofASeries(teamGame(status, false, null, Map.of()))))
                    .isEqualTo(expected);
        }

        @Test
        void whatALeagueGamesResultIs_decidesWhatCanBeDoneWithIt() {
            GameState begun = ofALeague(teamGame(GameStatus.COMPLETE, false, null, Map.of()));
            GameState ahead = ofALeague(teamGame(GameStatus.SCHEDULED, false, null, Map.of()));
            GameState cancelled = ofALeague(teamGame(GameStatus.CANCELLED, false, null, Map.of()));

            assertThat(possibleResultActions(ahead)).containsOnly(GameAction.FORFEIT, GameAction.REPORT_CANNOT_PLAY);
            assertThat(possibleResultActions(hasStarted(ahead))).doesNotContain(GameAction.REPORT_CANNOT_PLAY);
            assertThat(possibleResultActions(cancelled)).isEmpty();
            assertThat(possibleResultActions(begun))
                    .containsOnly(GameAction.REPORT_RESULT, GameAction.SETTLE_RESULT, GameAction.FORFEIT);
            assertThat(possibleResultActions(withResult(begun, reported())))
                    .containsOnly(
                            GameAction.REPORT_RESULT,
                            GameAction.SETTLE_RESULT,
                            GameAction.CONFIRM_RESULT,
                            GameAction.DISPUTE_RESULT,
                            GameAction.WITHDRAW_RESULT,
                            GameAction.REOPEN_RESULT,
                            GameAction.FORFEIT);
            assertThat(possibleResultActions(withResult(begun, confirmed())))
                    .containsOnly(GameAction.REPORT_RESULT, GameAction.SETTLE_RESULT, GameAction.REOPEN_RESULT);
            assertThat(possibleResultActions(withResult(begun, forfeited()))).containsOnly(GameAction.REOPEN_RESULT);
        }

        @ParameterizedTest
        @EnumSource
        void aGameOfNoLeague_hasNoResultToSettle(GameStatus status) {
            assertThat(possibleResultActions(teamGame(status, false, null, Map.of())))
                    .isEmpty();
        }

        @ParameterizedTest
        @EnumSource
        void aLeagueGame_takesAScoreByHandOnlyWhileItIsPlayed_andNeverAWinnerWithoutOne(GameStatus status) {
            GameState game = ofALeague(teamGame(status, false, null, Map.of()));

            assertThat(possible(GameAction.ENTER_RESULT, game)).isEqualTo(status == GameStatus.IN_PROGRESS);
            assertThat(possible(GameAction.RECORD_WITHOUT_SCORE, game)).isFalse();
            assertThat(possible(GameAction.FINALIZE_RESULTS, game)).isFalse();
            assertThat(possible(GameAction.UNFINALIZE_RESULTS, game)).isFalse();
        }

        private static Set<GameAction> possibleResultActions(GameState state) {
            return LEAGUE_RESULT_ACTIONS.stream()
                    .filter(action -> possible(action, state))
                    .collect(Collectors.toSet());
        }

        @Test
        void nobodyChoosesWhoSeesAGame_whileItsLeagueClosesIt() {
            GameState game = scheduledTeamGame(null, Map.of());

            assertThat(possible(GameAction.SET_VISIBILITY, ofALeague(game))).isTrue();
            assertThat(possible(GameAction.SET_VISIBILITY, ofALeague(game, true)))
                    .isFalse();
            assertThat(possible(GameAction.UPDATE, ofALeague(game, true))).isTrue();
        }

        @Test
        void joiningBeginsWithTheStart() {
            GameState team = scheduledTeamGame(null, Map.of(TEAM_ID, Set.of()));
            GameState singles = scheduledSinglesGame();

            assertThat(teamCanBeJoined(team)).isFalse();
            assertThat(teamCanBeJoined(hasStarted(team))).isTrue();
            assertThat(possible(GameAction.JOIN, singles)).isFalse();
            assertThat(possible(GameAction.JOIN, hasStarted(singles))).isTrue();
        }

        @ParameterizedTest
        @CsvSource({"false, false, false", "false, true, true", "true, false, false", "true, true, false"})
        void anAthlete_leavesAGameThatHasBegun_butNoneOfALeague(boolean inLeague, boolean begun, boolean expected) {
            GameState state = new GameState(
                    GameStatus.SCHEDULED,
                    false,
                    false,
                    inLeague,
                    false,
                    begun,
                    !begun,
                    true,
                    new ParticipationRule(ParticipationType.TEAM, null),
                    new Attendance(!begun, false, null, 1, 0),
                    Set.of(TEAM_ID),
                    Map.of(),
                    List.of(athlete(TEAM_ID, VIEWER_ID)),
                    noResult(),
                    VIEWER_ID);

            assertThat(possible(GameAction.LEAVE, state)).isEqualTo(expected);
        }

        @Test
        void anAthlete_leavesACancelledGame_alsoOneOfALeague() {
            GameState cancelled = teamGame(GameStatus.CANCELLED, false, null, Map.of(TEAM_ID, Set.of(VIEWER_ID)));

            assertThat(possible(GameAction.LEAVE, cancelled)).isTrue();
            assertThat(possible(GameAction.LEAVE, ofALeague(cancelled))).isTrue();
        }

        @Test
        void joiningAGame_isForSinglesGames_andForPeopleWhoDoNotPlayYet() {
            assertThat(possible(GameAction.JOIN, hasStarted(scheduledSinglesGame(OTHER_ATHLETE_ID))))
                    .isTrue();
            assertThat(possible(GameAction.JOIN, hasStarted(scheduledSinglesGame(VIEWER_ID))))
                    .isFalse();
            assertThat(possible(GameAction.JOIN, hasStarted(scheduledTeamGame(null, Map.of(TEAM_ID, Set.of())))))
                    .isFalse();
        }

        @Test
        void joiningASinglesGame_needsAFreeSide_andAGuestTakesOne() {
            Set<Long> oneAthlete = Set.of(OTHER_ATHLETE_ID);
            GameState alone = singlesGame(GameStatus.SCHEDULED, false, Map.of(20L, oneAthlete));
            GameState withAGuest = singlesGame(GameStatus.SCHEDULED, false, Map.of(20L, oneAthlete, 21L, Set.of()));

            assertThat(possible(GameAction.JOIN, hasStarted(alone))).isTrue();
            assertThat(possible(GameAction.JOIN, hasStarted(withAGuest))).isFalse();
        }

        @Test
        void aSinglesSide_isNoTeamToJoin_evenWithNobodyOnIt() {
            assertThat(teamCanBeJoined(singlesGame(GameStatus.IN_PROGRESS, false, Map.of(TEAM_ID, Set.of()))))
                    .isFalse();
        }

        @Test
        void addingATeam_needsAFreeSideOfATeamGame_andChangingTheOthersDoesNot() {
            GameState oneTeam = scheduledTeamGame(null, Map.of(TEAM_ID, Set.of()));
            GameState twoTeams = scheduledTeamGame(null, Map.of(TEAM_ID, Set.of(), OTHER_TEAM_ID, Set.of()));

            assertThat(possible(GameAction.ADD_TEAM, oneTeam)).isTrue();
            assertThat(possible(GameAction.ADD_TEAM, twoTeams)).isFalse();
            assertThat(possible(GameAction.ADD_TEAM, scheduledSinglesGame())).isFalse();
            assertThat(possible(GameAction.ADD_PARTICIPANTS, twoTeams)).isTrue();
            assertThat(possible(GameAction.MANAGE_SIDES, twoTeams)).isTrue();
            assertThat(possible(GameAction.MANAGE_SIDES, scheduledSinglesGame()))
                    .isFalse();
        }

        @Test
        void joiningATeam_needsRoomOnThatTeam() {
            Map<Long, Set<Long>> thisTeamFull = Map.of(TEAM_ID, Set.of(8L, 9L), OTHER_TEAM_ID, Set.of(12L));
            Map<Long, Set<Long>> otherTeamFull = Map.of(TEAM_ID, Set.of(8L), OTHER_TEAM_ID, Set.of(9L, 12L));

            assertThat(teamCanBeJoined(hasStarted(scheduledTeamGame(2, thisTeamFull))))
                    .isFalse();
            assertThat(teamCanBeJoined(hasStarted(scheduledTeamGame(2, otherTeamFull))))
                    .isTrue();
            assertThat(teamCanBeJoined(hasStarted(scheduledTeamGame(null, thisTeamFull))))
                    .as("without a maximum")
                    .isTrue();
        }

        @Test
        void aGuest_takesAPlaceOnTheirTeam() {
            ParticipationRule doubles = new ParticipationRule(ParticipationType.TEAM, 2);
            AthletePlaceRow athlete = athlete(TEAM_ID, OTHER_ATHLETE_ID);
            AthletePlaceRow guest = athlete(TEAM_ID, null);
            AthletePlaceRow guestWhoCannot =
                    new AthletePlaceRow(PLACE_ID, GAME_ID, TEAM_ID, null, GameAnswer.OUT, false, null);

            assertThat(teamCanBeJoined(doublesGame(doubles, athlete))).isTrue();
            assertThat(teamCanBeJoined(doublesGame(doubles, athlete, guest))).isFalse();
            assertThat(teamCanBeJoined(doublesGame(doubles, athlete, guestWhoCannot)))
                    .isTrue();
        }

        private static GameState doublesGame(ParticipationRule rule, AthletePlaceRow... team) {
            return state(GameStatus.IN_PROGRESS, false, rule, Set.of(TEAM_ID), List.of(team));
        }

        @Test
        void answering_isForEverybodyWhoIsNotInYet() {
            assertThat(possible(GameAction.ANSWER, viewerSaid(null, false))).isTrue();
            assertThat(possible(GameAction.ANSWER, viewerSaid(GameAnswer.OUT, false)))
                    .isTrue();
            assertThat(possible(GameAction.ANSWER, viewerSaid(GameAnswer.IN, true)))
                    .isFalse();
        }

        @Test
        void answeringWithATeam_isLikeJoiningIt_andNotForALeague() {
            GameState room = scheduledTeamGame(2, Map.of(TEAM_ID, Set.of(OTHER_ATHLETE_ID)));

            assertThat(teamCanBeAnswered(room)).isTrue();
            assertThat(teamCanBeAnswered(scheduledTeamGame(1, Map.of(TEAM_ID, Set.of(OTHER_ATHLETE_ID)))))
                    .isFalse();
            assertThat(teamCanBeAnswered(ofALeague(room))).isFalse();
            assertThat(teamCanBeAnswered(teamGame(GameStatus.IN_PROGRESS, false, null, Map.of(TEAM_ID, Set.of()))))
                    .isFalse();
        }

        @Test
        void answeringWithATeam_whenNoPlaceIsFree_isForPeopleWhoPlayAlready() {
            Attendance full = new Attendance(true, false, 1, 1, 0);
            Map<Long, Set<Long>> onTheOtherTeam = Map.of(TEAM_ID, Set.of(), OTHER_TEAM_ID, Set.of(VIEWER_ID));
            Map<Long, Set<Long>> othersPlay = Map.of(TEAM_ID, Set.of(), OTHER_TEAM_ID, Set.of(OTHER_ATHLETE_ID));

            assertThat(teamCanBeAnswered(withAttendance(scheduledTeamGame(null, othersPlay), full)))
                    .isFalse();
            assertThat(teamCanBeAnswered(withAttendance(scheduledTeamGame(null, onTheOtherTeam), full)))
                    .isTrue();
        }

        @Test
        void answeringWithATeam_passesNobodyWhoWaits_untilTheLastDay() {
            GameState team = scheduledTeamGame(null, Map.of(TEAM_ID, Set.of()));

            assertThat(teamCanBeAnswered(withAttendance(team, new Attendance(true, false, 2, 1, 1))))
                    .isFalse();
            assertThat(teamCanBeAnswered(withAttendance(team, new Attendance(true, true, 2, 1, 1))))
                    .isTrue();
        }

        @Test
        void bringingAGuest_needsAFreePlace_andPassesNobodyWhoWaits() {
            GameState playing = scheduledTeamGame(null, Map.of(TEAM_ID, Set.of(VIEWER_ID)));

            assertThat(possible(GameAction.BRING_GUEST, withAttendance(playing, new Attendance(true, false, 2, 1, 0))))
                    .isTrue();
            assertThat(possible(GameAction.BRING_GUEST, withAttendance(playing, new Attendance(true, false, 1, 1, 0))))
                    .isFalse();
            for (boolean lastDay : List.of(false, true)) {
                Attendance somebodyWaits = new Attendance(true, lastDay, 2, 1, 1);
                assertThat(possible(GameAction.BRING_GUEST, withAttendance(playing, somebodyWaits)))
                        .as("on the last day: %s", lastDay)
                        .isFalse();
            }
        }

        @Test
        void bringingAGuest_isPossibleTwice_andCountsOnlyTheViewersOwn() {
            AthletePlaceRow viewer = athlete(TEAM_ID, VIEWER_ID);
            AthletePlaceRow own = guestOf(VIEWER_ID);
            AthletePlaceRow anothers = guestOf(OTHER_ATHLETE_ID);
            AthletePlaceRow ofTheGame = guestOf(null);

            assertThat(possible(GameAction.BRING_GUEST, scheduledWith(viewer, own, anothers, anothers, ofTheGame)))
                    .isTrue();
            assertThat(possible(GameAction.BRING_GUEST, scheduledWith(viewer, own, own)))
                    .isFalse();
        }

        private static AthletePlaceRow guestOf(Long hostUserId) {
            return new AthletePlaceRow(PLACE_ID, GAME_ID, null, null, GameAnswer.IN, true, hostUserId);
        }

        private static GameState scheduledWith(AthletePlaceRow... athletes) {
            ParticipationRule teams = new ParticipationRule(ParticipationType.TEAM, null);
            return state(GameStatus.SCHEDULED, false, teams, Set.of(TEAM_ID), List.of(athletes));
        }

        @Test
        void puttingInOnASide_isForAGameThatIsAhead_andASideThatIsInIt() {
            Map<Long, Set<Long>> fullTeam = Map.of(TEAM_ID, Set.of(OTHER_ATHLETE_ID));

            assertThat(sideTakesParticipants(scheduledTeamGame(1, fullTeam))).isTrue();
            assertThat(sideTakesParticipants(teamGame(GameStatus.IN_PROGRESS, false, 1, fullTeam)))
                    .isFalse();
            assertThat(sideTakesParticipants(scheduledTeamGame(1, Map.of(OTHER_TEAM_ID, Set.of()))))
                    .isFalse();
        }

        @ParameterizedTest
        @MethodSource("leagueGames")
        void whoPlayedOnASideOfALeague_isCorrectedUntilTheResultIsSettled(
                GameStatus status, GameResult result, boolean expected) {
            GameState game = withResult(ofALeague(teamGame(status, false, null, Map.of(TEAM_ID, Set.of()))), result);

            assertThat(sideTakesParticipants(game)).isEqualTo(expected);
        }

        static Stream<Arguments> leagueGames() {
            return Stream.of(
                    Arguments.of(GameStatus.IN_PROGRESS, noResult(), true),
                    Arguments.of(GameStatus.COMPLETE, reported(), true),
                    Arguments.of(GameStatus.COMPLETE, confirmed(), false),
                    Arguments.of(GameStatus.COMPLETE, forfeited(), false),
                    Arguments.of(GameStatus.CANCELLED, noResult(), false));
        }

        @Test
        void onceClosed_aGameIsNotJoinedOrClosedAgain_andTheRestStaysPossible() {
            GameState over = teamGame(GameStatus.COMPLETE, false, null, Map.of(TEAM_ID, Set.of(OTHER_ATHLETE_ID)));
            GameState closed = withResult(over, confirmed());

            assertThat(teamCanBeJoined(over)).isTrue();
            assertThat(teamCanBeJoined(closed)).isFalse();
            assertThat(possibleActions(over)).contains(GameAction.FINALIZE_RESULTS);
            assertThat(possibleActions(closed))
                    .containsExactlyInAnyOrderElementsOf(Stream.concat(
                                    possibleActions(over).stream()
                                            .filter(action -> action != GameAction.FINALIZE_RESULTS),
                                    Stream.of(GameAction.UNFINALIZE_RESULTS))
                            .toList());
        }

        @Test
        void onceForfeited_aLeagueGameIsOnlyReopened_andItsPeopleAndMediaLookedAfter() {
            GameState forfeited =
                    withResult(ofALeague(teamGame(GameStatus.COMPLETE, false, null, Map.of())), forfeited());

            assertThat(possibleActions(forfeited))
                    .doesNotContain(
                            GameAction.UPDATE,
                            GameAction.SET_VISIBILITY,
                            GameAction.DELETE,
                            GameAction.ENTER_RESULT,
                            GameAction.ADD_PARTICIPANTS,
                            GameAction.MANAGE_SIDES,
                            GameAction.ADD_TEAM,
                            GameAction.ADD_MEDIA,
                            GameAction.FORFEIT)
                    .contains(GameAction.REOPEN_RESULT, GameAction.MODERATE_MEDIA);
        }

        private static Set<GameAction> possibleActions(GameState state) {
            return Stream.of(GameAction.values())
                    .filter(action -> possible(action, state))
                    .collect(Collectors.toSet());
        }

        private static boolean sideTakesParticipants(GameState state) {
            GameQuestion question = GameQuestion.ofSide(GAME_ID, TEAM_ID, GameSideAction.ADD_PARTICIPANTS);
            return GameRules.ruleFor(question).possibleNow().test(question, state);
        }

        @Test
        void withoutASide_nobodyEntersTheirOwnStatistics() {
            GameState withoutASide = state(
                    GameStatus.IN_PROGRESS,
                    false,
                    new ParticipationRule(ParticipationType.TEAM, null),
                    Set.of(TEAM_ID),
                    List.of(new AthletePlaceRow(PLACE_ID, GAME_ID, null, VIEWER_ID, GameAnswer.IN, true, null)));

            assertThat(possible(GameAction.ENTER_OWN_STATS, withoutASide)).isFalse();
            assertThat(possible(GameAction.LEAVE, withoutASide)).isTrue();
        }

        private static GameState viewerSaid(GameAnswer answer, boolean plays) {
            return state(
                    GameStatus.SCHEDULED,
                    false,
                    new ParticipationRule(ParticipationType.TEAM, null),
                    Set.of(TEAM_ID),
                    List.of(new AthletePlaceRow(PLACE_ID, GAME_ID, null, VIEWER_ID, answer, plays, null)));
        }

        private static boolean teamCanBeAnswered(GameState state) {
            GameQuestion question = GameQuestion.ofSide(GAME_ID, TEAM_ID, GameSideAction.ANSWER);
            return GameRules.ruleFor(question).possibleNow().test(question, state);
        }

        @Test
        void joiningATeam_isForPeopleWhoAreNotOnThatTeam() {
            Map<Long, Set<Long>> onThisTeam = Map.of(TEAM_ID, Set.of(VIEWER_ID), OTHER_TEAM_ID, Set.of());
            Map<Long, Set<Long>> onTheOtherTeam = Map.of(TEAM_ID, Set.of(), OTHER_TEAM_ID, Set.of(VIEWER_ID));

            assertThat(teamCanBeJoined(hasStarted(scheduledTeamGame(null, onThisTeam))))
                    .isFalse();
            assertThat(teamCanBeJoined(hasStarted(scheduledTeamGame(null, onTheOtherTeam))))
                    .isTrue();
        }

        @Test
        void joiningATeam_thatIsNotInTheGame_isNotPossible() {
            assertThat(teamCanBeJoined(hasStarted(scheduledTeamGame(null, Map.of(OTHER_TEAM_ID, Set.of())))))
                    .isFalse();
        }

        private static GameState stateThatFits(GameAction action, GameStatus status, boolean recorded) {
            if (action == GameAction.JOIN) {
                return singlesGame(status, recorded, Set.of());
            }
            return withWhatTheActionNeeds(action, teamGame(status, recorded, null, Map.of(TEAM_ID, Set.of(VIEWER_ID))));
        }

        private static boolean possible(GameAction action, GameState state) {
            GameQuestion question = GameQuestion.ofGame(GAME_ID, action);
            return GameRules.ruleFor(question).possibleNow().test(question, state);
        }

        private static boolean teamCanBeJoined(GameState state) {
            GameQuestion question = GameQuestion.ofSide(GAME_ID, TEAM_ID, GameSideAction.JOIN);
            return GameRules.ruleFor(question).possibleNow().test(question, state);
        }
    }

    @Nested
    class WhenArchived {

        @ParameterizedTest
        @EnumSource
        void everythingIsRefused_butEditorsAndMedia(GameAction action) {
            assertThat(GameWriteGate.isRefusedWhenArchived(
                            GameRules.GAME_RULES.get(action).write(), GameStatus.SCHEDULED))
                    .isEqualTo(!ALSO_WHEN_ARCHIVED.contains(action));
        }

        @Test
        void joiningATeam_isRefused() {
            assertThat(GameWriteGate.isRefusedWhenArchived(
                            GameRules.SIDE_RULES.get(GameSideAction.JOIN).write(), GameStatus.SCHEDULED))
                    .isTrue();
        }
    }

    @Nested
    class Policy {

        private static final GameState TEAM_GAME = teamGame(
                GameStatus.IN_PROGRESS,
                false,
                null,
                Map.of(TEAM_ID, Set.of(OTHER_ATHLETE_ID), OTHER_TEAM_ID, Set.of()));
        private static final Set<GameQuestion> JOINING = Set.of(
                GameQuestion.ofGame(GAME_ID, GameAction.JOIN),
                GameQuestion.ofSide(GAME_ID, TEAM_ID, GameSideAction.JOIN));

        static Stream<Arguments> thePolicyOfEveryAction() {
            return Stream.of(
                    Arguments.of(GameAction.UPDATE, "game", PlaygroundResourceAction.UPDATE),
                    Arguments.of(GameAction.SET_VISIBILITY, "game", PlaygroundResourceAction.SET_VISIBILITY),
                    Arguments.of(GameAction.CHANGE_GROUP, "game", PlaygroundResourceAction.CHANGE_GROUP),
                    Arguments.of(GameAction.DELETE, "game", PlaygroundResourceAction.DELETE),
                    Arguments.of(GameAction.START, "game", PlaygroundResourceAction.START),
                    Arguments.of(GameAction.END, "game", PlaygroundResourceAction.END),
                    Arguments.of(GameAction.CANCEL, "game", PlaygroundResourceAction.UPDATE),
                    Arguments.of(GameAction.RESUME, "game", PlaygroundResourceAction.UPDATE),
                    Arguments.of(GameAction.FINALIZE_RESULTS, "game", PlaygroundResourceAction.UPDATE),
                    Arguments.of(GameAction.UNFINALIZE_RESULTS, "game", PlaygroundResourceAction.UPDATE),
                    Arguments.of(GameAction.ENTER_RESULT, "game_result", PlaygroundResourceAction.ENTER),
                    Arguments.of(GameAction.RECORD_WITHOUT_SCORE, "game_result", PlaygroundResourceAction.ENTER),
                    Arguments.of(GameAction.REPORT_RESULT, "game_result", PlaygroundResourceAction.REPORT),
                    Arguments.of(GameAction.SETTLE_RESULT, "game_result", PlaygroundResourceAction.SETTLE),
                    Arguments.of(GameAction.CONFIRM_RESULT, "game_result", PlaygroundResourceAction.CONFIRM),
                    Arguments.of(GameAction.DISPUTE_RESULT, "game_result", PlaygroundResourceAction.DISPUTE),
                    Arguments.of(GameAction.REOPEN_RESULT, "game_result", PlaygroundResourceAction.REOPEN),
                    Arguments.of(GameAction.FORFEIT, "game_result", PlaygroundResourceAction.FORFEIT),
                    Arguments.of(
                            GameAction.REPORT_CANNOT_PLAY, "game_result", PlaygroundResourceAction.REPORT_CANNOT_PLAY),
                    Arguments.of(GameAction.MANAGE_EDITORS, "game", PlaygroundResourceAction.MANAGE_EDITORS),
                    Arguments.of(GameAction.INVITE, "game", PlaygroundResourceAction.SEND_INVITATION),
                    Arguments.of(GameAction.ADD_PARTICIPANTS, "game_side", PlaygroundResourceAction.CREATE),
                    Arguments.of(GameAction.MANAGE_SIDES, "game", PlaygroundResourceAction.MANAGE_SIDES),
                    Arguments.of(GameAction.ADD_TEAM, "game", PlaygroundResourceAction.MANAGE_SIDES),
                    Arguments.of(GameAction.ENTER_STATS, "athlete_stats", PlaygroundResourceAction.CREATE),
                    Arguments.of(GameAction.ENTER_OWN_STATS, "athlete_stats", PlaygroundResourceAction.CREATE),
                    Arguments.of(GameAction.ADD_MEDIA, "game_media", PlaygroundResourceAction.CREATE),
                    Arguments.of(GameAction.MODERATE_MEDIA, "game_media", PlaygroundResourceAction.DELETE),
                    Arguments.of(GameAction.ANSWER, "game", PlaygroundResourceAction.ANSWER),
                    Arguments.of(GameAction.BRING_GUEST, "game", PlaygroundResourceAction.BRING_GUEST),
                    Arguments.of(GameAction.LEAVE, "game_side", PlaygroundResourceAction.REMOVE_USER));
        }

        @ParameterizedTest
        @MethodSource("thePolicyOfEveryAction")
        void onATeamGame(GameAction action, String kind, PlaygroundResourceAction expected) {
            assertAsks(GameQuestion.ofGame(GAME_ID, action), TEAM_GAME, kind, expected);
        }

        @Test
        void takingBack_asksAboutTheSender_andWhenNothingWaitsWhoMaySend() {
            GameQuestion takingBack = GameQuestion.ofGame(GAME_ID, GameAction.WITHDRAW_RESULT);

            assertAsks(
                    takingBack,
                    withResult(ofALeague(TEAM_GAME), reported()),
                    "game_result",
                    PlaygroundResourceAction.WITHDRAW);
            assertAsks(takingBack, ofALeague(TEAM_GAME), "game_result", PlaygroundResourceAction.REPORT);
        }

        @Test
        void joiningATeam_asksForTheViewer() {
            PermissionActionsOnResource request = assertAsks(
                    GameQuestion.ofSide(GAME_ID, TEAM_ID, GameSideAction.JOIN),
                    TEAM_GAME,
                    "game_side",
                    PlaygroundResourceAction.ADD_USER);

            assertThat(attribute(request, "target_user_id")).isEqualTo(VIEWER_ID.toString());
        }

        @Test
        void puttingInOnASide_andTheResult_nameTheLeagueTeams() {
            GameState leagueGame = new GameState(
                    GameStatus.SCHEDULED,
                    false,
                    false,
                    true,
                    false,
                    false,
                    true,
                    true,
                    new ParticipationRule(ParticipationType.TEAM, null),
                    new Attendance(true, false, null, 0, 0),
                    Set.of(TEAM_ID),
                    Map.of(TEAM_ID, 60L),
                    List.of(),
                    reported(),
                    VIEWER_ID);
            GameQuestion confirming = GameQuestion.ofGame(GAME_ID, GameAction.CONFIRM_RESULT);

            PermissionActionsOnResource puttingIn = assertAsks(
                    GameQuestion.ofSide(GAME_ID, TEAM_ID, GameSideAction.ADD_PARTICIPANTS),
                    leagueGame,
                    "game_side",
                    PlaygroundResourceAction.ADD_USER);
            PermissionActionsOnResource joining =
                    ask(GameQuestion.ofSide(GAME_ID, TEAM_ID, GameSideAction.JOIN), leagueGame);

            assertThat(attribute(puttingIn, "side_league_team_id")).isEqualTo("60");
            assertThat(attribute(puttingIn, "target_user_id")).isNull();
            assertThat(attribute(joining, "side_league_team_id")).isNull();

            PermissionActionsOnResource confirmation = ask(confirming, leagueGame);
            assertThat(listAttribute(confirmation, "side_league_team_ids")).containsExactly("60");
            assertThat(attribute(confirmation, "reporting_league_team_id")).isEqualTo("60");
            assertThat(attribute(confirmation, "reported_by_id")).isEqualTo(OTHER_ATHLETE_ID.toString());
            assertThat(attribute(ask(confirming, withResult(leagueGame, noResult())), "reported_by_id"))
                    .isNull();
        }

        @Test
        void enteringForAnAthlete_namesTheirAccount_orTheTeamOfAPlayerWithoutOne() {
            GameState withAnAccount =
                    inALeague(new AthletePlaceRow(PLACE_ID, GAME_ID, TEAM_ID, OTHER_ATHLETE_ID, null, true, null));
            GameState withoutAnAccount =
                    inALeague(new AthletePlaceRow(PLACE_ID, GAME_ID, TEAM_ID, null, null, true, null));

            PermissionActionsOnResource ofTheAccount = assertAsks(
                    ENTERING_FOR_THE_ATHLETE, withAnAccount, "athlete_stats", PlaygroundResourceAction.CREATE);
            PermissionActionsOnResource ofTheName = ask(ENTERING_FOR_THE_ATHLETE, withoutAnAccount);

            assertThat(attribute(ofTheAccount, "target_user_id")).isEqualTo(OTHER_ATHLETE_ID.toString());
            assertThat(attribute(ofTheAccount, "side_league_team_id")).isNull();
            assertThat(attribute(ofTheName, "target_user_id")).isNull();
            assertThat(attribute(ofTheName, "side_league_team_id")).isEqualTo("60");
            assertThat(GameRules.asksAboutALeagueTeam(ENTERING_FOR_THE_ATHLETE, withAnAccount))
                    .isFalse();
            assertThat(GameRules.asksAboutALeagueTeam(ENTERING_FOR_THE_ATHLETE, withoutAnAccount))
                    .isTrue();
        }

        @Test
        void enteringForAnAthlete_isForWhoPlaysOnASide() {
            assertThat(mayBeEntered(new AthletePlaceRow(PLACE_ID, GAME_ID, TEAM_ID, null, null, true, null)))
                    .isTrue();
            assertThat(mayBeEntered(new AthletePlaceRow(PLACE_ID, GAME_ID, null, null, null, true, null)))
                    .isFalse();
            assertThat(mayBeEntered(new AthletePlaceRow(PLACE_ID, GAME_ID, TEAM_ID, null, GameAnswer.OUT, false, null)))
                    .isFalse();
            assertThat(mayBeEntered(new AthletePlaceRow(PLACE_ID + 1, GAME_ID, TEAM_ID, null, null, true, null)))
                    .isFalse();
        }

        private static boolean mayBeEntered(AthletePlaceRow athlete) {
            return GameRules.ruleFor(ENTERING_FOR_THE_ATHLETE)
                    .possibleNow()
                    .test(ENTERING_FOR_THE_ATHLETE, inALeague(athlete));
        }

        private static GameState inALeague(AthletePlaceRow athlete) {
            return new GameState(
                    GameStatus.IN_PROGRESS,
                    false,
                    false,
                    true,
                    false,
                    true,
                    false,
                    true,
                    new ParticipationRule(ParticipationType.TEAM, null),
                    new Attendance(false, false, null, 1, 0),
                    Set.of(TEAM_ID),
                    Map.of(TEAM_ID, 60L),
                    List.of(athlete),
                    noResult(),
                    VIEWER_ID);
        }

        private static List<String> listAttribute(PermissionActionsOnResource request, String name) {
            return request
                    .getResource()
                    .getAttributes()
                    .get(name)
                    .getAttributeValue()
                    .toValue()
                    .getListValue()
                    .getValuesList()
                    .stream()
                    .map(value -> value.getStringValue())
                    .toList();
        }

        @Test
        void joiningAndLeavingASinglesGame_askForTheViewer() {
            GameState singles = scheduledSinglesGame();

            PermissionActionsOnResource join = assertAsks(
                    GameQuestion.ofGame(GAME_ID, GameAction.JOIN),
                    singles,
                    "game_side",
                    PlaygroundResourceAction.ADD_USER);
            PermissionActionsOnResource leave = assertAsks(
                    GameQuestion.ofGame(GAME_ID, GameAction.LEAVE),
                    singles,
                    "game_side",
                    PlaygroundResourceAction.REMOVE_USER);

            assertThat(attribute(join, "target_user_id")).isEqualTo(VIEWER_ID.toString());
            assertThat(attribute(leave, "target_user_id")).isEqualTo(VIEWER_ID.toString());
        }

        static Stream<GameState> teamsAndSingles() {
            return Stream.of(TEAM_GAME, scheduledSinglesGame(VIEWER_ID));
        }

        @ParameterizedTest
        @MethodSource("teamsAndSingles")
        void leaving_asksAsAMemberWhoRemovesThemselves(GameState game) {
            PermissionActionsOnResource request = ask(GameQuestion.ofGame(GAME_ID, GameAction.LEAVE), game);

            assertThat(attribute(request, "target_user_id")).isEqualTo(VIEWER_ID.toString());
            assertThat(request.getResource()
                            .getAttributes()
                            .get("side_member_ids")
                            .getAttributeValue()
                            .toValue()
                            .getListValue()
                            .getValuesList())
                    .extracting(value -> value.getStringValue())
                    .containsExactly(VIEWER_ID.toString());
        }

        @Test
        void onlyOwnStatistics_nameTheViewer_andBothSayHowTheGameStands() {
            PermissionActionsOnResource anyones = ask(GameQuestion.ofGame(GAME_ID, GameAction.ENTER_STATS), TEAM_GAME);
            PermissionActionsOnResource own = ask(GameQuestion.ofGame(GAME_ID, GameAction.ENTER_OWN_STATS), TEAM_GAME);

            assertThat(attribute(anyones, "target_user_id")).isNull();
            assertThat(attribute(own, "target_user_id")).isEqualTo(VIEWER_ID.toString());
            assertThat(List.of(anyones, own)).allSatisfy(request -> {
                assertThat(attribute(request, "game_status")).isEqualTo(GameStatus.IN_PROGRESS.name());
                assertThat(attribute(request, "stat_entry_mode")).isEqualTo(StatEntryMode.SELF_REPORT.name());
            });
        }

        @Test
        void moderatingMedia_namesNobodyWhoAddedIt() {
            PermissionActionsOnResource request =
                    ask(GameQuestion.ofGame(GAME_ID, GameAction.MODERATE_MEDIA), TEAM_GAME);

            assertThat(request.getResource().getAttributes()).doesNotContainKey("game_media_creator_id");
        }

        @ParameterizedTest
        @MethodSource("everyQuestion")
        void everyQuestion_saysWhatTheGameBelongsTo(GameQuestion question) {
            assertThat(GameRules.policiesFor(question, factsOf(TEAM_GAME), withClosedPlace(TEAM_GAME)))
                    .allSatisfy(request ->
                            assertThat(attribute(request, "game_belongs_to")).isEqualTo("NOTHING"));
        }

        static Stream<GameQuestion> everyQuestion() {
            return Stream.concat(
                    Stream.concat(
                            Stream.of(GameQuestion.declining(GAME_ID), ENTERING_FOR_THE_ATHLETE),
                            Stream.of(GameSideAction.values())
                                    .map(action -> GameQuestion.ofSide(GAME_ID, TEAM_ID, action))),
                    Stream.of(GameAction.values()).map(action -> GameQuestion.ofGame(GAME_ID, action)));
        }

        @ParameterizedTest
        @MethodSource("everyQuestion")
        void onceThePlaceIsClosed_joiningAlsoAsksWhetherTheViewerIsInvolved_andNothingElseDoes(GameQuestion question) {
            assertThat(GameRules.policiesFor(question, factsOf(TEAM_GAME), TEAM_GAME))
                    .hasSize(1);

            List<PermissionActionsOnResource> requests =
                    GameRules.policiesFor(question, factsOf(TEAM_GAME), withClosedPlace(TEAM_GAME));
            if (JOINING.contains(question)) {
                assertThat(requests).hasSize(2);
                assertThat(requests.getLast().getResource().getKind()).isEqualTo("game");
                assertThat(requests.getLast().getResourceActions())
                        .containsExactly(PlaygroundResourceAction.READ_WHOLE_PLACE);
            } else {
                assertThat(requests).hasSize(1);
            }
        }

        @Test
        void onceThePlaceIsClosed_changingTeams_doesNotAskWhetherTheViewerIsInvolved() {
            GameState onTheOtherTeam = teamGame(
                    GameStatus.COMPLETE, false, null, Map.of(TEAM_ID, Set.of(), OTHER_TEAM_ID, Set.of(VIEWER_ID)));

            assertThat(GameRules.policiesFor(
                            GameQuestion.ofSide(GAME_ID, TEAM_ID, GameSideAction.JOIN),
                            factsOf(onTheOtherTeam),
                            withClosedPlace(onTheOtherTeam)))
                    .hasSize(1);
        }

        private static PermissionActionsOnResource assertAsks(
                GameQuestion question, GameState state, String kind, PlaygroundResourceAction expected) {
            PermissionActionsOnResource request = ask(question, state);

            assertThat(request.getResource().getKind()).isEqualTo(kind);
            assertThat(request.getResourceActions()).containsExactly(expected);
            return request;
        }

        private static PermissionActionsOnResource ask(GameQuestion question, GameState state) {
            return GameRules.ruleFor(question).policy().of(question, factsOf(state), state);
        }

        private static PolicyFacts factsOf(GameState state) {
            return new PolicyFacts(
                    new GameAuthScope(GAME_ID, GameVisibility.PUBLIC, null, null, state.recorded(), false),
                    new GameOwnership(OWNER_ID, List.of()),
                    StatEntryMode.SELF_REPORT,
                    false);
        }

        private static String attribute(PermissionActionsOnResource request, String name) {
            PermissionAttribute attribute =
                    request.getResource().getAttributes().get(name);
            return attribute == null
                    ? null
                    : attribute.getAttributeValue().toValue().getStringValue();
        }
    }

    private static GameState teamGame(
            GameStatus status, boolean recorded, Integer maxTeamSize, Map<Long, Set<Long>> athletesByTeam) {
        ParticipationRule rule = new ParticipationRule(ParticipationType.TEAM, maxTeamSize);
        return state(status, recorded, rule, athletesByTeam.keySet(), playing(athletesByTeam));
    }

    private static GameState withClosedPlace(GameState state) {
        return new GameState(
                state.status(),
                state.recorded(),
                state.ofSeries(),
                state.inLeague(),
                state.closedByItsLeague(),
                state.begun(),
                state.startAhead(),
                false,
                state.rule(),
                state.attendance(),
                state.sideIds(),
                state.leagueTeamIdBySideId(),
                state.athletes(),
                state.result(),
                state.viewerId());
    }

    private static GameState withAttendance(GameState state, Attendance attendance) {
        return new GameState(
                state.status(),
                state.recorded(),
                state.ofSeries(),
                state.inLeague(),
                state.closedByItsLeague(),
                state.begun(),
                state.startAhead(),
                state.placeOpen(),
                state.rule(),
                attendance,
                state.sideIds(),
                state.leagueTeamIdBySideId(),
                state.athletes(),
                state.result(),
                state.viewerId());
    }

    private static GameState ofASeries(GameState state) {
        return new GameState(
                state.status(),
                state.recorded(),
                true,
                state.inLeague(),
                state.closedByItsLeague(),
                state.begun(),
                state.startAhead(),
                state.placeOpen(),
                state.rule(),
                state.attendance(),
                state.sideIds(),
                state.leagueTeamIdBySideId(),
                state.athletes(),
                state.result(),
                state.viewerId());
    }

    private static GameState ofALeague(GameState state) {
        return ofALeague(state, false);
    }

    private static GameState ofALeague(GameState state, boolean closed) {
        return new GameState(
                state.status(),
                state.recorded(),
                state.ofSeries(),
                true,
                closed,
                state.begun(),
                state.startAhead(),
                state.placeOpen(),
                state.rule(),
                state.attendance(),
                state.sideIds(),
                state.leagueTeamIdBySideId(),
                state.athletes(),
                state.result(),
                state.viewerId());
    }

    private static GameState state(
            GameStatus status,
            boolean recorded,
            ParticipationRule rule,
            Set<Long> sideIds,
            List<AthletePlaceRow> athletes) {
        long playing = athletes.stream().filter(AthletePlaceRow::plays).count();
        boolean coming = status == GameStatus.SCHEDULED;
        boolean begun = !coming && status != GameStatus.CANCELLED;
        Attendance attendance = new Attendance(coming, false, null, playing, 0);
        return new GameState(
                status,
                recorded,
                false,
                false,
                false,
                begun,
                !begun,
                true,
                rule,
                attendance,
                sideIds,
                Map.of(),
                athletes,
                noResult(),
                VIEWER_ID);
    }

    private static GameState hasStarted(GameState scheduled) {
        return new GameState(
                scheduled.status(),
                scheduled.recorded(),
                scheduled.ofSeries(),
                scheduled.inLeague(),
                scheduled.closedByItsLeague(),
                true,
                false,
                scheduled.placeOpen(),
                scheduled.rule(),
                new Attendance(false, false, null, scheduled.attendance().playing(), 0),
                scheduled.sideIds(),
                scheduled.leagueTeamIdBySideId(),
                scheduled.athletes(),
                scheduled.result(),
                scheduled.viewerId());
    }

    private static GameState withResult(GameState state, GameResult result) {
        return new GameState(
                state.status(),
                state.recorded(),
                state.ofSeries(),
                state.inLeague(),
                state.closedByItsLeague(),
                state.begun(),
                state.startAhead(),
                state.placeOpen(),
                state.rule(),
                state.attendance(),
                state.sideIds(),
                state.leagueTeamIdBySideId(),
                state.athletes(),
                result,
                state.viewerId());
    }

    private static GameState withWhatTheActionNeeds(GameAction action, GameState state) {
        return switch (action) {
            case REPORT_RESULT, SETTLE_RESULT, FORFEIT, REPORT_CANNOT_PLAY -> ofALeague(state);
            case CONFIRM_RESULT, DISPUTE_RESULT, WITHDRAW_RESULT -> withResult(ofALeague(state), reported());
            case REOPEN_RESULT -> withResult(ofALeague(state), confirmed());
            case UNFINALIZE_RESULTS -> withResult(state, confirmed());
            default -> state;
        };
    }

    private static GameResult noResult() {
        return new GameResult(GAME_ID);
    }

    private static GameResult reported() {
        GameResult result = noResult();
        result.report(OTHER_ATHLETE_ID, TEAM_ID, Instant.EPOCH);
        return result;
    }

    private static GameResult confirmed() {
        GameResult result = reported();
        result.confirm(OWNER_ID, Instant.EPOCH);
        return result;
    }

    private static GameResult forfeited() {
        GameResult result = confirmed();
        result.state(StatedResult.FORFEIT, TEAM_ID);
        return result;
    }

    private static List<AthletePlaceRow> playing(Map<Long, Set<Long>> athletesBySide) {
        return athletesBySide.entrySet().stream()
                .flatMap(side -> side.getValue().stream().map(userId -> athlete(side.getKey(), userId)))
                .toList();
    }

    private static AthletePlaceRow athlete(Long sideId, Long userId) {
        return new AthletePlaceRow(PLACE_ID, GAME_ID, sideId, userId, null, true, null);
    }

    private static GameState scheduledTeamGame(Integer maxTeamSize, Map<Long, Set<Long>> athletesByTeam) {
        return teamGame(GameStatus.SCHEDULED, false, maxTeamSize, athletesByTeam);
    }

    private static GameState scheduledSinglesGame(Long... athletes) {
        return singlesGame(GameStatus.SCHEDULED, false, Set.of(athletes));
    }

    private static GameState singlesGame(GameStatus status, boolean recorded, Set<Long> athletes) {
        Map<Long, Set<Long>> athletesBySide =
                athletes.stream().collect(Collectors.toMap(athlete -> 100 + athlete, Set::of));
        return singlesGame(status, recorded, athletesBySide);
    }

    private static GameState singlesGame(GameStatus status, boolean recorded, Map<Long, Set<Long>> athletesBySide) {
        ParticipationRule rule = new ParticipationRule(ParticipationType.INDIVIDUAL, null);
        return state(status, recorded, rule, athletesBySide.keySet(), playing(athletesBySide));
    }
}
