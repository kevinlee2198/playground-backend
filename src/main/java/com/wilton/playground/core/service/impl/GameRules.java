package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.shared.GameStatus.CANCELLED;
import static com.wilton.playground.common.shared.GameStatus.COMPLETE;
import static com.wilton.playground.common.shared.GameStatus.IN_PROGRESS;
import static com.wilton.playground.common.shared.GameStatus.SCHEDULED;
import static com.wilton.playground.core.service.GameWriteKind.CANCEL;
import static com.wilton.playground.core.service.GameWriteKind.DELETE;
import static com.wilton.playground.core.service.GameWriteKind.EDIT;
import static com.wilton.playground.core.service.GameWriteKind.EDITORS;
import static com.wilton.playground.core.service.GameWriteKind.END;
import static com.wilton.playground.core.service.GameWriteKind.FINALIZE;
import static com.wilton.playground.core.service.GameWriteKind.INVITE;
import static com.wilton.playground.core.service.GameWriteKind.MEDIA;
import static com.wilton.playground.core.service.GameWriteKind.RESULT;
import static com.wilton.playground.core.service.GameWriteKind.ROSTER;
import static com.wilton.playground.core.service.GameWriteKind.START;
import static com.wilton.playground.core.service.GameWriteKind.STATS;
import static com.wilton.playground.core.service.GameWriteKind.UNFINALIZE;

import com.wilton.playground.common.security.ResourceAttributeEnricher;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.GameResult;
import com.wilton.playground.core.repository.AthletePlaceRow;
import com.wilton.playground.core.service.GameAction;
import com.wilton.playground.core.service.GameAthleteAction;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameQuestion.Declining;
import com.wilton.playground.core.service.GameQuestion.OfAthlete;
import com.wilton.playground.core.service.GameQuestion.OfGame;
import com.wilton.playground.core.service.GameQuestion.OfSide;
import com.wilton.playground.core.service.GameSideAction;
import com.wilton.playground.core.service.GameWriteKind;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Predicate;

final class GameRules {

    static final String GAME_RESULT = "game_result";

    private static final String GAME = "game";
    private static final String GAME_MEDIA = "game_media";
    private static final String ATHLETE_STATS = "athlete_stats";

    static final Map<GameAction, GameRule> GAME_RULES = Map.ofEntries(
            rule(GameAction.UPDATE, game(PlaygroundResourceAction.UPDATE), EDIT, notCalledOff()),
            rule(
                    GameAction.SET_VISIBILITY,
                    game(PlaygroundResourceAction.SET_VISIBILITY),
                    EDIT,
                    notCalledOff().and(when(state -> !state.closedByItsLeague()))),
            rule(
                    GameAction.CHANGE_GROUP,
                    game(PlaygroundResourceAction.CHANGE_GROUP),
                    EDIT,
                    notCalledOff().and(when(state -> !state.ofSeries()))),
            rule(
                    GameAction.DELETE,
                    GameRules::deleteGame,
                    DELETE,
                    when(state -> !state.hasASettledLeagueResult())
                            .and(during(IN_PROGRESS, COMPLETE).or(when(state -> !state.ofSeries())))),
            rule(GameAction.START, amongAthletes(GAME, PlaygroundResourceAction.START), START, during(SCHEDULED)),
            rule(GameAction.END, amongAthletes(GAME, PlaygroundResourceAction.END), END, during(IN_PROGRESS)),
            rule(GameAction.CANCEL, game(PlaygroundResourceAction.UPDATE), CANCEL, during(SCHEDULED)),
            rule(
                    GameAction.RESUME,
                    game(PlaygroundResourceAction.UPDATE),
                    CANCEL,
                    during(CANCELLED).and(when(GameState::startAhead))),
            rule(
                    GameAction.FINALIZE_RESULTS,
                    game(PlaygroundResourceAction.UPDATE),
                    FINALIZE,
                    during(COMPLETE).and(notConfirmed()).and(notLogged()).and(outsideALeague())),
            rule(
                    GameAction.UNFINALIZE_RESULTS,
                    game(PlaygroundResourceAction.UPDATE),
                    UNFINALIZE,
                    when(GameState::isConfirmed).and(outsideALeague())),
            rule(GameAction.ENTER_RESULT, GameRules::enterResult, EDIT, when(GameState::takesAScore)),
            rule(
                    GameAction.RECORD_WITHOUT_SCORE,
                    GameRules::enterResult,
                    EDIT,
                    when(GameState::takesAWinnerWithoutAScore)),
            rule(
                    GameAction.REPORT_RESULT,
                    result(PlaygroundResourceAction.REPORT),
                    RESULT,
                    when(GameState::takesAReport)),
            rule(
                    GameAction.SETTLE_RESULT,
                    result(PlaygroundResourceAction.SETTLE),
                    RESULT,
                    when(GameState::takesAReport)),
            rule(
                    GameAction.CONFIRM_RESULT,
                    result(PlaygroundResourceAction.CONFIRM),
                    RESULT,
                    when(GameState::hasAWaitingResult)),
            rule(
                    GameAction.DISPUTE_RESULT,
                    result(PlaygroundResourceAction.DISPUTE),
                    RESULT,
                    when(GameState::hasAWaitingResult)),
            rule(GameAction.WITHDRAW_RESULT, GameRules::withdraw, RESULT, when(GameState::hasAWaitingResult)),
            rule(
                    GameAction.REOPEN_RESULT,
                    result(PlaygroundResourceAction.REOPEN),
                    RESULT,
                    when(GameState::hasAResultToReopen)),
            rule(GameAction.FORFEIT, result(PlaygroundResourceAction.FORFEIT), RESULT, when(GameState::canBeForfeited)),
            rule(
                    GameAction.REPORT_CANNOT_PLAY,
                    result(PlaygroundResourceAction.REPORT_CANNOT_PLAY),
                    RESULT,
                    coming().and(when(GameState::inLeague))),
            rule(GameAction.MANAGE_EDITORS, game(PlaygroundResourceAction.MANAGE_EDITORS), EDITORS, always()),
            rule(
                    GameAction.INVITE,
                    game(PlaygroundResourceAction.SEND_INVITATION),
                    INVITE,
                    during(SCHEDULED, IN_PROGRESS)),
            rule(GameAction.ADD_PARTICIPANTS, GameRules::createSide, ROSTER, notCalledOff()),
            rule(
                    GameAction.MANAGE_SIDES,
                    GameRules::manageSides,
                    ROSTER,
                    notCalledOff().and(when(state -> !state.isSingles()))),
            rule(
                    GameAction.ADD_TEAM,
                    GameRules::manageSides,
                    ROSTER,
                    notCalledOff().and(when(GameState::hasRoomForATeam))),
            rule(GameAction.ENTER_STATS, GameRules::enterAnyStats, STATS, always()),
            rule(GameAction.ENTER_OWN_STATS, GameRules::enterOwnStats, STATS, when(GameState::viewerPlaysOnASide)),
            rule(
                    GameAction.ADD_MEDIA,
                    amongAthletes(GAME_MEDIA, PlaygroundResourceAction.CREATE),
                    MEDIA,
                    during(IN_PROGRESS, COMPLETE).and(notForfeited())),
            rule(
                    GameAction.MODERATE_MEDIA,
                    amongAthletes(GAME_MEDIA, PlaygroundResourceAction.DELETE),
                    MEDIA,
                    always()),
            rule(
                    GameAction.JOIN,
                    GameRules::join,
                    ROSTER,
                    openForJoining().and(when(state -> !state.viewerPlays() && state.hasRoomForSingles()))),
            rule(GameAction.ANSWER, GameRules::answer, ROSTER, coming().and(when(state -> !state.viewerSaidIn()))),
            rule(
                    GameAction.BRING_GUEST,
                    amongAthletes(GAME, PlaygroundResourceAction.BRING_GUEST),
                    ROSTER,
                    coming().and(when(state -> state.viewerPlays()
                            && state.viewerMayHaveAnotherGuest()
                            && state.attendance().letsAGuestIn()))),
            rule(
                    GameAction.LEAVE,
                    GameRules::leave,
                    ROSTER,
                    when(state -> state.viewerPlays()
                            && !state.attendance().coming()
                            && !(state.inLeague() && state.begun()))));

    static final Map<GameSideAction, GameRule> SIDE_RULES = Map.ofEntries(
            rule(GameSideAction.JOIN, GameRules::join, ROSTER, openForJoining().and(roomForTheViewer())),
            rule(
                    GameSideAction.ANSWER,
                    GameRules::answer,
                    ROSTER,
                    coming().and(outsideALeague()).and(roomForTheViewer())),
            rule(
                    GameSideAction.ADD_PARTICIPANTS,
                    GameRules::changeSide,
                    ROSTER,
                    coming().or(beingCorrectedInALeague())
                            .and((question, state) -> question instanceof OfSide side
                                    && state.sideIds().contains(side.sideId()))));

    static final Map<GameAthleteAction, GameRule> ATHLETE_RULES = Map.ofEntries(rule(
            GameAthleteAction.ENTER_STATS,
            GameRules::enterStatsOfTheAthlete,
            STATS,
            (question, state) -> athleteAskedAbout(question, state) != null));

    private static final GameRule DECLINING = new GameRule(GameRules::answer, ROSTER, coming());

    private GameRules() {}

    @FunctionalInterface
    interface PolicyOf {
        PermissionActionsOnResource of(GameQuestion question, PolicyFacts facts, GameState state);
    }

    record GameRule(PolicyOf policy, GameWriteKind write, BiPredicate<GameQuestion, GameState> possibleNow) {}

    static GameRule ruleFor(GameQuestion question) {
        return switch (question) {
            case OfGame ofGame -> GAME_RULES.get(ofGame.action());
            case OfSide ofSide -> SIDE_RULES.get(ofSide.action());
            case OfAthlete ofAthlete -> ATHLETE_RULES.get(ofAthlete.action());
            case Declining _ -> DECLINING;
        };
    }

    static boolean isStoppedByABlock(GameQuestion question, GameState state) {
        return isJoin(question) || isAnswer(question) && !state.viewerIsOnASideInALeague();
    }

    private static boolean isJoin(GameQuestion question) {
        return asks(question, GameAction.JOIN, GameSideAction.JOIN);
    }

    private static boolean isAnswer(GameQuestion question) {
        return asks(question, GameAction.ANSWER, GameSideAction.ANSWER);
    }

    private static boolean asks(GameQuestion question, GameAction gameAction, GameSideAction sideAction) {
        return switch (question) {
            case OfGame ofGame -> ofGame.action() == gameAction;
            case OfSide ofSide -> ofSide.action() == sideAction;
            case OfAthlete _, Declining _ -> false;
        };
    }

    static List<PermissionActionsOnResource> policiesFor(GameQuestion question, PolicyFacts facts, GameState state) {
        PermissionActionsOnResource policy = ruleFor(question).policy().of(question, facts, state);
        return isJoin(question) && !state.placeOpen() && !state.viewerPlays()
                ? List.of(policy, readWholePlace(question, facts, state))
                : List.of(policy);
    }

    private static <A extends Enum<A>> Map.Entry<A, GameRule> rule(
            A action, PolicyOf policy, GameWriteKind write, BiPredicate<GameQuestion, GameState> possibleNow) {
        return Map.entry(action, new GameRule(policy, write, possibleNow));
    }

    private static BiPredicate<GameQuestion, GameState> when(Predicate<GameState> possible) {
        return (_, state) -> possible.test(state);
    }

    private static BiPredicate<GameQuestion, GameState> always() {
        return when(_ -> true);
    }

    private static BiPredicate<GameQuestion, GameState> during(GameStatus... statuses) {
        Set<GameStatus> possible = Set.of(statuses);
        return when(state -> possible.contains(state.status()));
    }

    private static BiPredicate<GameQuestion, GameState> notCalledOff() {
        return during(SCHEDULED, IN_PROGRESS, COMPLETE).and(notForfeited());
    }

    private static BiPredicate<GameQuestion, GameState> notForfeited() {
        return when(state -> !state.isForfeited());
    }

    private static BiPredicate<GameQuestion, GameState> notConfirmed() {
        return when(state -> !state.isConfirmed());
    }

    private static BiPredicate<GameQuestion, GameState> notLogged() {
        return when(state -> !state.recorded());
    }

    private static BiPredicate<GameQuestion, GameState> outsideALeague() {
        return when(state -> !state.inLeague());
    }

    private static BiPredicate<GameQuestion, GameState> openForJoining() {
        return during(SCHEDULED, IN_PROGRESS, COMPLETE)
                .and(notConfirmed())
                .and(when(GameState::begun))
                .and(notLogged());
    }

    private static BiPredicate<GameQuestion, GameState> coming() {
        return when(state -> state.attendance().coming());
    }

    private static BiPredicate<GameQuestion, GameState> beingCorrectedInALeague() {
        return when(state -> state.inLeague() && state.begun() && !state.hasASettledLeagueResult());
    }

    private static BiPredicate<GameQuestion, GameState> roomForTheViewer() {
        return (question, state) -> question instanceof OfSide side
                && !state.viewerPlaysOn(side.sideId())
                && state.hasRoomOn(side.sideId())
                && state.letsTheViewerIn();
    }

    private static PermissionActionsOnResource answer(GameQuestion question, PolicyFacts facts, GameState state) {
        return ask(
                question,
                GAME,
                PlaygroundResourceAction.ANSWER,
                scoped(
                        facts,
                        ResourceAttributeEnrichers.gameReadContext(
                                facts.ownership().ownerId(),
                                facts.ownership().editorIds(),
                                facts.scope().audience(),
                                state.placeUserIds(),
                                facts.scope().linkAccess())));
    }

    private static PolicyOf game(PlaygroundResourceAction action) {
        return (question, facts, _) ->
                ask(question, GAME, action, RosterResources.game(facts.scope(), facts.ownership()));
    }

    private static PermissionActionsOnResource deleteGame(GameQuestion question, PolicyFacts facts, GameState state) {
        return ask(
                question,
                GAME,
                PlaygroundResourceAction.DELETE,
                ResourceAttributeEnrichers.withAddedAndNeverCounted(
                        RosterResources.game(facts.scope(), facts.ownership()), facts.addedAndNeverCounted()));
    }

    private static PolicyOf amongAthletes(String kind, PlaygroundResourceAction action) {
        return (question, facts, state) -> ask(
                question,
                kind,
                action,
                RosterResources.gameWithAthletes(facts.scope(), facts.ownership(), state.athleteUserIds()));
    }

    private static PermissionActionsOnResource readWholePlace(
            GameQuestion question, PolicyFacts facts, GameState state) {
        return ask(
                question,
                GAME,
                PlaygroundResourceAction.READ_WHOLE_PLACE,
                RosterResources.side(
                        facts.scope(),
                        facts.ownership(),
                        state.placeUserIds(),
                        List.of(),
                        state.isConfirmed(),
                        state.viewerId()));
    }

    private static PermissionActionsOnResource changeSide(GameQuestion question, PolicyFacts facts, GameState state) {
        return ask(
                question,
                RosterResources.GAME_SIDE,
                PlaygroundResourceAction.ADD_USER,
                RosterResources.sideOfLeagueTeam(
                        facts.scope(),
                        facts.ownership(),
                        state.placeUserIds(),
                        state.isConfirmed(),
                        leagueTeamAskedAbout(question, state)));
    }

    static boolean asksAboutALeagueTeam(GameQuestion question, GameState state) {
        return ruleFor(question).write() == RESULT || leagueTeamAskedAbout(question, state) != null;
    }

    private static Long leagueTeamAskedAbout(GameQuestion question, GameState state) {
        if (question instanceof OfSide(Long _, Long sideId, GameSideAction action)
                && action == GameSideAction.ADD_PARTICIPANTS) {
            return state.leagueTeamIdBySideId().get(sideId);
        }
        AthletePlaceRow athlete = athleteAskedAbout(question, state);
        return athlete != null && athlete.userId() == null
                ? state.leagueTeamIdBySideId().get(athlete.sideId())
                : null;
    }

    private static AthletePlaceRow athleteAskedAbout(GameQuestion question, GameState state) {
        return question instanceof OfAthlete ofAthlete ? state.athleteOnASide(ofAthlete.athleteId()) : null;
    }

    private static PermissionActionsOnResource enterResult(GameQuestion question, PolicyFacts facts, GameState state) {
        return ask(question, GAME_RESULT, PlaygroundResourceAction.ENTER, whoPlaysUntilClosed(facts, state));
    }

    private static PermissionActionsOnResource manageSides(GameQuestion question, PolicyFacts facts, GameState state) {
        return ask(question, GAME, PlaygroundResourceAction.MANAGE_SIDES, whoPlaysUntilClosed(facts, state));
    }

    private static ResourceAttributeEnricher whoPlaysUntilClosed(PolicyFacts facts, GameState state) {
        return ResourceAttributeEnrichers.withResultConfirmed(
                RosterResources.gameWithAthletes(facts.scope(), facts.ownership(), state.athleteUserIds()),
                state.isConfirmed());
    }

    private static PolicyOf result(PlaygroundResourceAction action) {
        return (question, facts, state) ->
                aboutTheResult(question, action, facts.scope().leagueId(), resultContext(state));
    }

    private static PermissionActionsOnResource withdraw(GameQuestion question, PolicyFacts facts, GameState state) {
        PlaygroundResourceAction action =
                state.hasAWaitingResult() ? PlaygroundResourceAction.WITHDRAW : PlaygroundResourceAction.REPORT;
        return result(action).of(question, facts, state);
    }

    private static ResourceAttributeEnricher resultContext(GameState state) {
        GameResult result = state.result();
        Long reportedSideId = result.getReportedSideId();
        return ResourceAttributeEnrichers.gameResultContext(
                state.leagueTeamIdBySideId().values(),
                state.athleteUserIds(),
                result.getReportedById(),
                reportedSideId == null ? null : state.leagueTeamIdBySideId().get(reportedSideId),
                state.isConfirmed());
    }

    static PermissionActionsOnResource reportBeforeTheLock(
            Long gameId, Long leagueId, Collection<Long> sideLeagueTeamIds) {
        return aboutTheResult(
                GameQuestion.ofGame(gameId, GameAction.REPORT_RESULT),
                PlaygroundResourceAction.REPORT,
                leagueId,
                ResourceAttributeEnrichers.gameResultContext(sideLeagueTeamIds, List.of(), null, null, false));
    }

    private static PermissionActionsOnResource aboutTheResult(
            GameQuestion question,
            PlaygroundResourceAction action,
            Long leagueId,
            ResourceAttributeEnricher resultContext) {
        return ask(
                question, GAME_RESULT, action, ResourceAttributeEnrichers.withGameScope(resultContext, null, leagueId));
    }

    private static PermissionActionsOnResource createSide(GameQuestion question, PolicyFacts facts, GameState state) {
        return side(question, PlaygroundResourceAction.CREATE, facts, state, List.of(), null);
    }

    private static PermissionActionsOnResource join(GameQuestion question, PolicyFacts facts, GameState state) {
        return side(question, PlaygroundResourceAction.ADD_USER, facts, state, List.of(), state.viewerId());
    }

    private static PermissionActionsOnResource leave(GameQuestion question, PolicyFacts facts, GameState state) {
        return side(
                question,
                PlaygroundResourceAction.REMOVE_USER,
                facts,
                state,
                List.of(state.viewerId()),
                state.viewerId());
    }

    private static PermissionActionsOnResource side(
            GameQuestion question,
            PlaygroundResourceAction action,
            PolicyFacts facts,
            GameState state,
            List<Long> memberUserIds,
            Long targetUserId) {
        return ask(
                question,
                RosterResources.GAME_SIDE,
                action,
                RosterResources.side(
                        facts.scope(),
                        facts.ownership(),
                        state.placeUserIds(),
                        memberUserIds,
                        state.isConfirmed(),
                        targetUserId));
    }

    private static PermissionActionsOnResource enterAnyStats(
            GameQuestion question, PolicyFacts facts, GameState state) {
        return enterStats(question, facts, state, null);
    }

    private static PermissionActionsOnResource enterOwnStats(
            GameQuestion question, PolicyFacts facts, GameState state) {
        return enterStats(question, facts, state, state.viewerId());
    }

    private static PermissionActionsOnResource enterStatsOfTheAthlete(
            GameQuestion question, PolicyFacts facts, GameState state) {
        AthletePlaceRow athlete = athleteAskedAbout(question, state);
        return enterStats(question, facts, state, athlete == null ? null : athlete.userId());
    }

    private static PermissionActionsOnResource enterStats(
            GameQuestion question, PolicyFacts facts, GameState state, Long targetUserId) {
        ResourceAttributeEnricher ofTheGame = ResourceAttributeEnrichers.statisticContext(
                facts.ownership().ownerId(),
                facts.ownership().editorIds(),
                state.athleteUserIds(),
                state.status().name(),
                state.isConfirmed(),
                state.isForfeited(),
                facts.statEntryMode().name(),
                targetUserId);
        return ask(
                question,
                ATHLETE_STATS,
                PlaygroundResourceAction.CREATE,
                scoped(
                        facts,
                        ResourceAttributeEnrichers.withSideLeagueTeam(
                                ofTheGame, leagueTeamAskedAbout(question, state))));
    }

    private static ResourceAttributeEnricher scoped(PolicyFacts facts, ResourceAttributeEnricher base) {
        return ResourceAttributeEnrichers.withGameScope(
                base, facts.scope().groupId(), facts.scope().leagueId());
    }

    private static PermissionActionsOnResource ask(
            GameQuestion question, String kind, PlaygroundResourceAction action, ResourceAttributeEnricher enricher) {
        PermissionResource resource = PermissionResource.builder()
                .kind(kind)
                .id(resourceId(question))
                .attributes(enricher.enrich())
                .build();
        return new PermissionActionsOnResource(resource, action);
    }

    private static String resourceId(GameQuestion question) {
        return switch (question) {
            case OfGame(Long gameId, GameAction action) -> action + ":game-" + gameId;
            case OfSide(Long gameId, Long sideId, GameSideAction action) ->
                action + ":game-" + gameId + ":side-" + sideId;
            case OfAthlete(Long gameId, Long athleteId, GameAthleteAction action) ->
                action + ":game-" + gameId + ":athlete-" + athleteId;
            case Declining(Long gameId) -> "DECLINE:game-" + gameId;
        };
    }
}
