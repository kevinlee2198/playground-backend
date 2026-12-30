package com.wilton.playground.core.service.impl;

import static java.util.Map.entry;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.Action;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.service.GameInviteeResolver.GameInvitees;
import com.wilton.playground.core.service.GameOwnershipResolver.GameOwnership;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.impl.GameState.SideAthletes;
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
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.FieldSource;
import org.junit.jupiter.params.provider.MethodSource;

class GameRulesTest {

    private static final Long GAME_ID = 100L;
    private static final Long TEAM_ID = 10L;
    private static final Long OTHER_TEAM_ID = 11L;
    private static final Long OWNER_ID = 1L;
    private static final Long VIEWER_ID = 7L;
    private static final Long OTHER_ATHLETE_ID = 8L;

    private static final Set<GameStatus> EVERY_STATUS = EnumSet.allOf(GameStatus.class);
    private static final Set<GameStatus> NOT_CALLED_OFF =
            EnumSet.of(GameStatus.SCHEDULED, GameStatus.IN_PROGRESS, GameStatus.COMPLETE, GameStatus.FINALIZED);
    private static final Set<GameStatus> OPEN_TO_JOIN =
            EnumSet.of(GameStatus.SCHEDULED, GameStatus.IN_PROGRESS, GameStatus.COMPLETE);

    private static final Map<Action, Set<GameStatus>> POSSIBLE_WHEN = Map.ofEntries(
            entry(Action.UPDATE, NOT_CALLED_OFF),
            entry(Action.DELETE, EVERY_STATUS),
            entry(Action.START, EnumSet.of(GameStatus.SCHEDULED)),
            entry(Action.END, EnumSet.of(GameStatus.IN_PROGRESS)),
            entry(Action.FINALIZE_RESULTS, EnumSet.of(GameStatus.COMPLETE)),
            entry(Action.UNFINALIZE_RESULTS, EnumSet.of(GameStatus.FINALIZED)),
            entry(Action.MANAGE_EDITORS, EVERY_STATUS),
            entry(Action.INVITE, EnumSet.of(GameStatus.SCHEDULED, GameStatus.IN_PROGRESS)),
            entry(Action.ADD_PARTICIPANTS, NOT_CALLED_OFF),
            entry(Action.ADD_TEAM, NOT_CALLED_OFF),
            entry(Action.ENTER_STATS, EVERY_STATUS),
            entry(Action.ENTER_OWN_STATS, EVERY_STATUS),
            entry(Action.ADD_MEDIA, EnumSet.of(GameStatus.IN_PROGRESS, GameStatus.COMPLETE, GameStatus.FINALIZED)),
            entry(Action.MODERATE_MEDIA, EVERY_STATUS),
            entry(Action.JOIN, OPEN_TO_JOIN),
            entry(Action.LEAVE, EVERY_STATUS));

    private static final Set<Action> ONLY_FOR_AN_ATHLETE = EnumSet.of(Action.ENTER_OWN_STATS, Action.LEAVE);
    private static final Set<Action> NEVER_ON_A_LOGGED_GAME = EnumSet.of(Action.FINALIZE_RESULTS, Action.JOIN);
    private static final Set<Action> ALSO_WHEN_ARCHIVED =
            EnumSet.of(Action.MANAGE_EDITORS, Action.ADD_MEDIA, Action.MODERATE_MEDIA);

    @Nested
    @Tag("conventions")
    class Tables {

        @Test
        void everyAction_hasARule() {
            assertThat(GameRules.GAME_RULES).containsOnlyKeys(GameQuestion.ACTIONS_ON_A_GAME);
        }

        @ParameterizedTest
        @EnumSource(Action.class)
        void aGameCanBeAskedAbout_exactlyWhatItHasARuleFor(Action action) {
            if (GameRules.GAME_RULES.containsKey(action)) {
                assertThat(GameQuestion.ofGame(GAME_ID, action).action()).isEqualTo(action);
            } else {
                assertThatIllegalArgumentException().isThrownBy(() -> GameQuestion.ofGame(GAME_ID, action));
            }
        }

        @ParameterizedTest
        @EnumSource(Action.class)
        void aTeamCanBeAskedAbout_exactlyWhatItHasARuleFor(Action action) {
            if (GameRules.SIDE_RULES.containsKey(action)) {
                assertThat(GameQuestion.ofSide(GAME_ID, TEAM_ID, action).action())
                        .isEqualTo(action);
            } else {
                assertThatIllegalArgumentException().isThrownBy(() -> GameQuestion.ofSide(GAME_ID, TEAM_ID, action));
            }
        }
    }

    @Nested
    class PossibleNow {

        static Stream<Action> everyActionButJoin() {
            return GameQuestion.ACTIONS_ON_A_GAME.stream().filter(action -> action != Action.JOIN);
        }

        static Stream<Arguments> everyActionInEveryStatus() {
            return GameQuestion.ACTIONS_ON_A_GAME.stream()
                    .flatMap(action -> Stream.of(GameStatus.values()).map(status -> Arguments.of(action, status)));
        }

        @ParameterizedTest
        @MethodSource("everyActionInEveryStatus")
        void onAGame_followsTheStatus(Action action, GameStatus status) {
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
        @MethodSource("everyActionButJoin")
        void whenOnlyOthersPlay_theViewerCannotLeaveOrEnterTheirOwnStatistics(Action action) {
            GameStatus status = POSSIBLE_WHEN.get(action).iterator().next();
            GameState othersPlay = teamGame(status, false, null, Map.of(TEAM_ID, Set.of(OTHER_ATHLETE_ID)));

            assertThat(possible(action, othersPlay)).isEqualTo(!ONLY_FOR_AN_ATHLETE.contains(action));
        }

        @ParameterizedTest
        @EnumSource(
                value = Action.class,
                names = {"ENTER_OWN_STATS", "LEAVE"})
        void aSinglesAthlete_leavesAndEntersTheirOwnStatistics(Action action) {
            assertThat(possible(action, scheduledSinglesGame(OTHER_ATHLETE_ID, VIEWER_ID)))
                    .isTrue();
        }

        @Test
        void joiningAGame_isForSinglesGames_andForPeopleWhoDoNotPlayYet() {
            assertThat(possible(Action.JOIN, scheduledSinglesGame(OTHER_ATHLETE_ID)))
                    .isTrue();
            assertThat(possible(Action.JOIN, scheduledSinglesGame(VIEWER_ID))).isFalse();
            assertThat(possible(Action.JOIN, scheduledTeamGame(null, Map.of(TEAM_ID, Set.of()))))
                    .isFalse();
        }

        @Test
        void joiningASinglesGame_needsAFreeSide_andAGuestTakesOne() {
            Set<Long> oneAthlete = Set.of(OTHER_ATHLETE_ID);
            GameState alone = singlesGame(GameStatus.SCHEDULED, false, Map.of(20L, oneAthlete));
            GameState withAGuest = singlesGame(GameStatus.SCHEDULED, false, Map.of(20L, oneAthlete, 21L, Set.of()));

            assertThat(possible(Action.JOIN, alone)).isTrue();
            assertThat(possible(Action.JOIN, withAGuest)).isFalse();
        }

        @Test
        void aSinglesSide_isNoTeamToJoin_evenWithNobodyOnIt() {
            assertThat(teamCanBeJoined(singlesGame(GameStatus.SCHEDULED, false, Map.of(TEAM_ID, Set.of()))))
                    .isFalse();
        }

        @Test
        void addingATeam_needsAFreeSideOfATeamGame_andChangingTheOthersDoesNot() {
            GameState oneTeam = scheduledTeamGame(null, Map.of(TEAM_ID, Set.of()));
            GameState twoTeams = scheduledTeamGame(null, Map.of(TEAM_ID, Set.of(), OTHER_TEAM_ID, Set.of()));

            assertThat(possible(Action.ADD_TEAM, oneTeam)).isTrue();
            assertThat(possible(Action.ADD_TEAM, twoTeams)).isFalse();
            assertThat(possible(Action.ADD_TEAM, scheduledSinglesGame())).isFalse();
            assertThat(possible(Action.ADD_PARTICIPANTS, twoTeams)).isTrue();
        }

        @Test
        void joiningATeam_needsRoomOnThatTeam() {
            Map<Long, Set<Long>> thisTeamFull = Map.of(TEAM_ID, Set.of(8L, 9L), OTHER_TEAM_ID, Set.of(12L));
            Map<Long, Set<Long>> otherTeamFull = Map.of(TEAM_ID, Set.of(8L), OTHER_TEAM_ID, Set.of(9L, 12L));

            assertThat(teamCanBeJoined(scheduledTeamGame(2, thisTeamFull))).isFalse();
            assertThat(teamCanBeJoined(scheduledTeamGame(2, otherTeamFull))).isTrue();
            assertThat(teamCanBeJoined(scheduledTeamGame(null, thisTeamFull)))
                    .as("without a maximum")
                    .isTrue();
        }

        @Test
        void aGuest_takesAPlaceOnTheirTeam() {
            ParticipationRule doubles = new ParticipationRule(ParticipationType.TEAM, 2);
            Set<Long> oneAthlete = Set.of(OTHER_ATHLETE_ID);

            assertThat(teamCanBeJoined(scheduledGameWith(doubles, new SideAthletes(oneAthlete, 1))))
                    .isTrue();
            assertThat(teamCanBeJoined(scheduledGameWith(doubles, new SideAthletes(oneAthlete, 2))))
                    .isFalse();
        }

        private static GameState scheduledGameWith(ParticipationRule rule, SideAthletes team) {
            return new GameState(GameStatus.SCHEDULED, false, true, rule, Map.of(TEAM_ID, team), VIEWER_ID);
        }

        @Test
        void joiningATeam_isForPeopleWhoAreNotOnThatTeam() {
            Map<Long, Set<Long>> onThisTeam = Map.of(TEAM_ID, Set.of(VIEWER_ID), OTHER_TEAM_ID, Set.of());
            Map<Long, Set<Long>> onTheOtherTeam = Map.of(TEAM_ID, Set.of(), OTHER_TEAM_ID, Set.of(VIEWER_ID));

            assertThat(teamCanBeJoined(scheduledTeamGame(null, onThisTeam))).isFalse();
            assertThat(teamCanBeJoined(scheduledTeamGame(null, onTheOtherTeam))).isTrue();
        }

        @Test
        void joiningATeam_thatIsNotInTheGame_isNotPossible() {
            assertThat(teamCanBeJoined(scheduledTeamGame(null, Map.of(OTHER_TEAM_ID, Set.of()))))
                    .isFalse();
        }

        private static GameState stateThatFits(Action action, GameStatus status, boolean recorded) {
            if (action == Action.JOIN) {
                return singlesGame(status, recorded, Set.of());
            }
            return teamGame(status, recorded, null, Map.of(TEAM_ID, Set.of(VIEWER_ID)));
        }

        private static boolean possible(Action action, GameState state) {
            GameQuestion question = GameQuestion.ofGame(GAME_ID, action);
            return GameRules.ruleFor(question).possibleNow().test(question, state);
        }

        private static boolean teamCanBeJoined(GameState state) {
            GameQuestion question = GameQuestion.ofSide(GAME_ID, TEAM_ID, Action.JOIN);
            return GameRules.ruleFor(question).possibleNow().test(question, state);
        }
    }

    @Nested
    class WhenArchived {

        @ParameterizedTest
        @FieldSource("com.wilton.playground.core.service.GameQuestion#ACTIONS_ON_A_GAME")
        void everythingIsRefused_butEditorsAndMedia(Action action) {
            assertThat(GameWriteGate.isRefusedWhenArchived(
                            GameRules.GAME_RULES.get(action).write(), GameStatus.SCHEDULED))
                    .isEqualTo(!ALSO_WHEN_ARCHIVED.contains(action));
        }

        @Test
        void joiningATeam_isRefused() {
            assertThat(GameWriteGate.isRefusedWhenArchived(
                            GameRules.SIDE_RULES.get(Action.JOIN).write(), GameStatus.SCHEDULED))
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

        static Stream<Arguments> thePolicyOfEveryAction() {
            return Stream.of(
                    Arguments.of(Action.UPDATE, "game", PlaygroundResourceAction.UPDATE),
                    Arguments.of(Action.DELETE, "game", PlaygroundResourceAction.DELETE),
                    Arguments.of(Action.START, "game", PlaygroundResourceAction.START),
                    Arguments.of(Action.END, "game", PlaygroundResourceAction.END),
                    Arguments.of(Action.FINALIZE_RESULTS, "game", PlaygroundResourceAction.UPDATE),
                    Arguments.of(Action.UNFINALIZE_RESULTS, "game", PlaygroundResourceAction.UPDATE),
                    Arguments.of(Action.MANAGE_EDITORS, "game", PlaygroundResourceAction.MANAGE_EDITORS),
                    Arguments.of(Action.INVITE, "game", PlaygroundResourceAction.SEND_INVITATION),
                    Arguments.of(Action.ADD_PARTICIPANTS, "game_side", PlaygroundResourceAction.CREATE),
                    Arguments.of(Action.ADD_TEAM, "game_side", PlaygroundResourceAction.CREATE),
                    Arguments.of(Action.ENTER_STATS, "player_stats", PlaygroundResourceAction.CREATE),
                    Arguments.of(Action.ENTER_OWN_STATS, "player_stats", PlaygroundResourceAction.CREATE),
                    Arguments.of(Action.ADD_MEDIA, "game_media", PlaygroundResourceAction.CREATE),
                    Arguments.of(Action.MODERATE_MEDIA, "game_media", PlaygroundResourceAction.DELETE),
                    Arguments.of(Action.LEAVE, "game_side", PlaygroundResourceAction.REMOVE_USER));
        }

        @ParameterizedTest
        @MethodSource("thePolicyOfEveryAction")
        void onATeamGame(Action action, String kind, PlaygroundResourceAction expected) {
            assertAsks(GameQuestion.ofGame(GAME_ID, action), TEAM_GAME, kind, expected);
        }

        @Test
        void joiningATeam_asksForTheViewer() {
            PermissionActionsOnResource request = assertAsks(
                    GameQuestion.ofSide(GAME_ID, TEAM_ID, Action.JOIN),
                    TEAM_GAME,
                    "game_side",
                    PlaygroundResourceAction.ADD_USER);

            assertThat(attribute(request, "target_user_id")).isEqualTo(VIEWER_ID.toString());
        }

        @Test
        void joiningAndLeavingASinglesGame_askForTheViewer() {
            GameState singles = scheduledSinglesGame();

            PermissionActionsOnResource join = assertAsks(
                    GameQuestion.ofGame(GAME_ID, Action.JOIN), singles, "game_side", PlaygroundResourceAction.ADD_USER);
            PermissionActionsOnResource leave = assertAsks(
                    GameQuestion.ofGame(GAME_ID, Action.LEAVE),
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
            PermissionActionsOnResource request = ask(GameQuestion.ofGame(GAME_ID, Action.LEAVE), game);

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
            PermissionActionsOnResource anyones = ask(GameQuestion.ofGame(GAME_ID, Action.ENTER_STATS), TEAM_GAME);
            PermissionActionsOnResource own = ask(GameQuestion.ofGame(GAME_ID, Action.ENTER_OWN_STATS), TEAM_GAME);

            assertThat(attribute(anyones, "target_user_id")).isNull();
            assertThat(attribute(own, "target_user_id")).isEqualTo(VIEWER_ID.toString());
            assertThat(List.of(anyones, own)).allSatisfy(request -> {
                assertThat(attribute(request, "game_status")).isEqualTo(GameStatus.IN_PROGRESS.name());
                assertThat(attribute(request, "stat_entry_mode")).isEqualTo(StatEntryMode.SELF_REPORT.name());
                assertThat(request.getResource()
                                .getAttributes()
                                .get("game_result_reported")
                                .getAttributeValue()
                                .toValue()
                                .getBoolValue())
                        .isTrue();
            });
        }

        @Test
        void moderatingMedia_namesNobodyWhoAddedIt() {
            PermissionActionsOnResource request = ask(GameQuestion.ofGame(GAME_ID, Action.MODERATE_MEDIA), TEAM_GAME);

            assertThat(request.getResource().getAttributes()).doesNotContainKey("game_media_creator_id");
        }

        static Stream<GameQuestion> everyQuestion() {
            return Stream.concat(
                    Stream.of(GameQuestion.ofSide(GAME_ID, TEAM_ID, Action.JOIN)),
                    GameQuestion.ACTIONS_ON_A_GAME.stream().map(action -> GameQuestion.ofGame(GAME_ID, action)));
        }

        @ParameterizedTest
        @MethodSource("everyQuestion")
        void onceThePlaceIsClosed_joiningAlsoAsksWhetherTheViewerIsInvolved_andNothingElseDoes(GameQuestion question) {
            assertThat(GameRules.policiesFor(question, factsOf(TEAM_GAME), TEAM_GAME))
                    .hasSize(1);

            List<PermissionActionsOnResource> requests =
                    GameRules.policiesFor(question, factsOf(TEAM_GAME), withClosedPlace(TEAM_GAME));
            if (question.action() == Action.JOIN) {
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
                            GameQuestion.ofSide(GAME_ID, TEAM_ID, Action.JOIN),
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
                    new GameAuthScope(GAME_ID, state.status(), GameVisibility.PUBLIC, null, null, state.recorded()),
                    new GameOwnership(OWNER_ID, List.of()),
                    new GameInvitees(List.of(), List.of()),
                    true,
                    StatEntryMode.SELF_REPORT);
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
        return new GameState(status, recorded, true, rule, withoutGuests(athletesByTeam), VIEWER_ID);
    }

    private static GameState withClosedPlace(GameState state) {
        return new GameState(
                state.status(), state.recorded(), false, state.rule(), state.athletesBySide(), state.viewerId());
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
        return new GameState(status, recorded, true, rule, withoutGuests(athletesBySide), VIEWER_ID);
    }

    private static Map<Long, SideAthletes> withoutGuests(Map<Long, Set<Long>> athletesBySide) {
        return athletesBySide.entrySet().stream()
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        side -> new SideAthletes(
                                side.getValue(), side.getValue().size())));
    }
}
