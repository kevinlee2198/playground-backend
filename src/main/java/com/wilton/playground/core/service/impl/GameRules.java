package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.shared.GameStatus.COMPLETE;
import static com.wilton.playground.common.shared.GameStatus.FINALIZED;
import static com.wilton.playground.common.shared.GameStatus.IN_PROGRESS;
import static com.wilton.playground.common.shared.GameStatus.SCHEDULED;
import static com.wilton.playground.core.service.GameWriteKind.DELETE;
import static com.wilton.playground.core.service.GameWriteKind.EDIT;
import static com.wilton.playground.core.service.GameWriteKind.EDITORS;
import static com.wilton.playground.core.service.GameWriteKind.END;
import static com.wilton.playground.core.service.GameWriteKind.FINALIZE;
import static com.wilton.playground.core.service.GameWriteKind.INVITE;
import static com.wilton.playground.core.service.GameWriteKind.MEDIA;
import static com.wilton.playground.core.service.GameWriteKind.ROSTER;
import static com.wilton.playground.core.service.GameWriteKind.START;
import static com.wilton.playground.core.service.GameWriteKind.STATS;
import static com.wilton.playground.core.service.GameWriteKind.UNFINALIZE;

import com.wilton.playground.common.security.ResourceAttributeEnricher;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.Action;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameWriteKind;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Predicate;

final class GameRules {

    private static final String GAME = "game";
    private static final String TEAM_INSTANCE = "team-instance";
    private static final String INDIVIDUAL_PARTICIPANT = "individual-participant";
    private static final String GAME_MEDIA = "game_media";
    private static final String PLAYER_STATS = "player_stats";

    static final Map<Action, GameRule> GAME_RULES = Map.ofEntries(
            rule(Action.UPDATE, game(PlaygroundResourceAction.UPDATE), EDIT, notCalledOff()),
            rule(Action.DELETE, game(PlaygroundResourceAction.DELETE), DELETE, always()),
            rule(Action.START, game(PlaygroundResourceAction.START), START, during(SCHEDULED)),
            rule(Action.END, game(PlaygroundResourceAction.END), END, during(IN_PROGRESS)),
            rule(
                    Action.FINALIZE_RESULTS,
                    game(PlaygroundResourceAction.UPDATE),
                    FINALIZE,
                    during(COMPLETE).and(notLogged())),
            rule(Action.UNFINALIZE_RESULTS, game(PlaygroundResourceAction.UPDATE), UNFINALIZE, during(FINALIZED)),
            rule(Action.MANAGE_EDITORS, game(PlaygroundResourceAction.MANAGE_EDITORS), EDITORS, always()),
            rule(Action.INVITE, game(PlaygroundResourceAction.SEND_INVITATION), INVITE, during(SCHEDULED, IN_PROGRESS)),
            rule(Action.ADD_PARTICIPANTS, GameRules::createTeamInstance, ROSTER, notCalledOff()),
            rule(
                    Action.ADD_TEAM,
                    GameRules::createTeamInstance,
                    ROSTER,
                    notCalledOff().and(when(GameState::hasRoomForATeam))),
            rule(Action.ENTER_STATS, GameRules::enterAnyStats, STATS, always()),
            rule(Action.ENTER_OWN_STATS, GameRules::enterOwnStats, STATS, when(GameState::viewerPlays)),
            rule(
                    Action.ADD_MEDIA,
                    media(PlaygroundResourceAction.CREATE),
                    MEDIA,
                    during(IN_PROGRESS, COMPLETE, FINALIZED)),
            rule(Action.MODERATE_MEDIA, media(PlaygroundResourceAction.DELETE), MEDIA, always()),
            rule(
                    Action.JOIN,
                    individualParticipant(PlaygroundResourceAction.CREATE),
                    ROSTER,
                    openToTheViewer().and(when(GameState::hasRoomForSingles))),
            rule(Action.LEAVE, GameRules::leave, ROSTER, when(GameState::viewerPlays)));

    static final Map<Action, GameRule> TEAM_RULES = Map.ofEntries(rule(
            Action.JOIN,
            GameRules::joinTeamInstance,
            ROSTER,
            openToTheViewer().and((question, state) -> state.hasRoomOn(question.teamInstanceId()))));

    private GameRules() {}

    @FunctionalInterface
    interface PolicyOf {
        PermissionActionsOnResource of(GameQuestion question, PolicyFacts facts, GameState state);
    }

    record GameRule(PolicyOf policy, GameWriteKind write, BiPredicate<GameQuestion, GameState> possibleNow) {}

    static GameRule ruleFor(GameQuestion question) {
        return (question.teamInstanceId() == null ? GAME_RULES : TEAM_RULES).get(question.action());
    }

    static List<PermissionActionsOnResource> policiesFor(GameQuestion question, PolicyFacts facts, GameState state) {
        PermissionActionsOnResource policy = ruleFor(question).policy().of(question, facts, state);
        return question.action() == Action.JOIN && !state.placeOpen()
                ? List.of(policy, readWholePlace(question, facts, state))
                : List.of(policy);
    }

    private static Map.Entry<Action, GameRule> rule(
            Action action, PolicyOf policy, GameWriteKind write, BiPredicate<GameQuestion, GameState> possibleNow) {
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
        return during(SCHEDULED, IN_PROGRESS, COMPLETE, FINALIZED);
    }

    private static BiPredicate<GameQuestion, GameState> notLogged() {
        return when(state -> !state.recorded());
    }

    private static BiPredicate<GameQuestion, GameState> openToTheViewer() {
        return during(SCHEDULED, IN_PROGRESS, COMPLETE).and(notLogged()).and(when(state -> !state.viewerPlays()));
    }

    private static PolicyOf game(PlaygroundResourceAction action) {
        return (question, facts, _) -> ask(
                question,
                GAME,
                action,
                scoped(
                        facts,
                        ResourceAttributeEnrichers.gameOwnership(
                                facts.ownership().ownerId(), facts.ownership().editorIds())));
    }

    private static PolicyOf media(PlaygroundResourceAction action) {
        return (question, facts, state) -> ask(
                question,
                GAME_MEDIA,
                action,
                ResourceAttributeEnrichers.gameContext(
                        facts.ownership().ownerId(), facts.ownership().editorIds(), state.playerIds()));
    }

    private static PolicyOf individualParticipant(PlaygroundResourceAction action) {
        return (question, facts, state) -> ask(
                question,
                INDIVIDUAL_PARTICIPANT,
                action,
                RosterResources.individualParticipant(
                        facts.scope(), facts.ownership(), facts.invitees(), state.viewerId()));
    }

    private static PermissionActionsOnResource readWholePlace(
            GameQuestion question, PolicyFacts facts, GameState state) {
        return ask(
                question,
                GAME,
                PlaygroundResourceAction.READ_WHOLE_PLACE,
                RosterResources.individualParticipant(
                        facts.scope(), facts.ownership(), facts.invitees(), state.viewerId()));
    }

    private static PermissionActionsOnResource createTeamInstance(
            GameQuestion question, PolicyFacts facts, GameState state) {
        return teamInstance(question, PlaygroundResourceAction.CREATE, facts, List.of(), null);
    }

    private static PermissionActionsOnResource joinTeamInstance(
            GameQuestion question, PolicyFacts facts, GameState state) {
        return teamInstance(question, PlaygroundResourceAction.ADD_USER, facts, List.of(), state.viewerId());
    }

    private static PermissionActionsOnResource leave(GameQuestion question, PolicyFacts facts, GameState state) {
        return state.isSingles()
                ? individualParticipant(PlaygroundResourceAction.DELETE).of(question, facts, state)
                : teamInstance(
                        question,
                        PlaygroundResourceAction.REMOVE_USER,
                        facts,
                        List.of(state.viewerId()),
                        state.viewerId());
    }

    private static PermissionActionsOnResource teamInstance(
            GameQuestion question,
            PlaygroundResourceAction action,
            PolicyFacts facts,
            List<Long> rosterUserIds,
            Long targetUserId) {
        return ask(
                question,
                TEAM_INSTANCE,
                action,
                RosterResources.teamInstance(
                        facts.scope(), facts.ownership(), facts.invitees(), rosterUserIds, targetUserId));
    }

    private static PermissionActionsOnResource enterAnyStats(
            GameQuestion question, PolicyFacts facts, GameState state) {
        return enterStats(question, facts, state, null);
    }

    private static PermissionActionsOnResource enterOwnStats(
            GameQuestion question, PolicyFacts facts, GameState state) {
        return enterStats(question, facts, state, state.viewerId());
    }

    private static PermissionActionsOnResource enterStats(
            GameQuestion question, PolicyFacts facts, GameState state, Long targetUserId) {
        return ask(
                question,
                PLAYER_STATS,
                PlaygroundResourceAction.CREATE,
                scoped(
                        facts,
                        ResourceAttributeEnrichers.statisticContext(
                                facts.ownership().ownerId(),
                                facts.ownership().editorIds(),
                                state.playerIds(),
                                state.status().name(),
                                facts.resultReported(),
                                facts.statEntryMode().name(),
                                targetUserId)));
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
        String ofGame = question.action() + ":game-" + question.gameId();
        return question.teamInstanceId() == null ? ofGame : ofGame + ":team-" + question.teamInstanceId();
    }
}
