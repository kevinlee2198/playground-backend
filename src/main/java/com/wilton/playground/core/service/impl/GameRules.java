package com.wilton.playground.core.service.impl;

import static java.util.Map.entry;

import com.wilton.playground.common.security.ResourceAttributeEnricher;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.Action;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.ParticipationType;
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

    static final Map<SportType, String> STAT_RESOURCE_BY_SPORT = Map.of(
            SportType.BASKETBALL, "basketball-stats",
            SportType.FOOTBALL, "football-offensive-stats",
            SportType.BASEBALL, "baseball-batting-stats",
            SportType.TENNIS, "tennis-stats",
            SportType.VOLLEYBALL, "volleyball-stats",
            SportType.PICKLEBALL, "pickleball-stats");

    static final Map<Action, GameRule> GAME_RULES = Map.ofEntries(
            entry(
                    Action.UPDATE,
                    new GameRule(game(PlaygroundResourceAction.UPDATE), GameWriteKind.EDIT, notCalledOff())),
            entry(Action.DELETE, new GameRule(game(PlaygroundResourceAction.DELETE), GameWriteKind.DELETE, always())),
            entry(
                    Action.START,
                    new GameRule(
                            game(PlaygroundResourceAction.START), GameWriteKind.START, during(GameStatus.SCHEDULED))),
            entry(
                    Action.END,
                    new GameRule(
                            game(PlaygroundResourceAction.END), GameWriteKind.END, during(GameStatus.IN_PROGRESS))),
            entry(
                    Action.FINALIZE_RESULTS,
                    new GameRule(
                            game(PlaygroundResourceAction.UPDATE),
                            GameWriteKind.FINALIZE,
                            when(state -> state.status() == GameStatus.COMPLETE && !state.recorded()))),
            entry(
                    Action.UNFINALIZE_RESULTS,
                    new GameRule(
                            game(PlaygroundResourceAction.UPDATE),
                            GameWriteKind.UNFINALIZE,
                            during(GameStatus.FINALIZED))),
            entry(
                    Action.MANAGE_EDITORS,
                    new GameRule(game(PlaygroundResourceAction.ADD_EDITOR), GameWriteKind.EDITORS, always())),
            entry(
                    Action.INVITE,
                    new GameRule(
                            game(PlaygroundResourceAction.SEND_INVITATION),
                            GameWriteKind.INVITE,
                            during(GameStatus.SCHEDULED, GameStatus.IN_PROGRESS))),
            entry(
                    Action.ADD_PARTICIPANTS,
                    new GameRule(GameRules::createTeamInstance, GameWriteKind.ROSTER, notCalledOff())),
            entry(Action.ENTER_STATS, new GameRule(GameRules::enterAnyStats, GameWriteKind.STATS, always())),
            entry(
                    Action.ENTER_OWN_STATS,
                    new GameRule(GameRules::enterOwnStats, GameWriteKind.STATS, when(GameState::viewerPlays))),
            entry(
                    Action.ADD_MEDIA,
                    new GameRule(
                            media(PlaygroundResourceAction.CREATE),
                            GameWriteKind.MEDIA,
                            during(GameStatus.IN_PROGRESS, GameStatus.COMPLETE, GameStatus.FINALIZED))),
            entry(
                    Action.MODERATE_MEDIA,
                    new GameRule(media(PlaygroundResourceAction.DELETE), GameWriteKind.MEDIA, always())),
            entry(
                    Action.JOIN,
                    new GameRule(
                            individualParticipant(PlaygroundResourceAction.CREATE),
                            GameWriteKind.ROSTER,
                            when(state -> isSingles(state) && isOpenToTheViewer(state)))),
            entry(Action.LEAVE, new GameRule(GameRules::leave, GameWriteKind.ROSTER, when(GameState::viewerPlays))));

    static final Map<Action, GameRule> TEAM_RULES = Map.of(
            Action.JOIN,
            new GameRule(
                    GameRules::joinTeamInstance,
                    GameWriteKind.ROSTER,
                    (question, state) -> state.hasRoomOn(question.teamInstanceId()) && isOpenToTheViewer(state)));

    private GameRules() {}

    @FunctionalInterface
    interface PolicyOf {
        PermissionActionsOnResource of(GameQuestion question, PolicyFacts facts, GameState state);
    }

    record GameRule(PolicyOf policy, GameWriteKind write, BiPredicate<GameQuestion, GameState> possibleNow) {}

    static GameRule ruleFor(GameQuestion question) {
        return (question.teamInstanceId() == null ? GAME_RULES : TEAM_RULES).get(question.action());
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
        return during(GameStatus.SCHEDULED, GameStatus.IN_PROGRESS, GameStatus.COMPLETE, GameStatus.FINALIZED);
    }

    private static boolean isSingles(GameState state) {
        return state.participationType() == ParticipationType.INDIVIDUAL;
    }

    private static boolean isOpenToTheViewer(GameState state) {
        boolean open =
                switch (state.status()) {
                    case SCHEDULED, IN_PROGRESS, COMPLETE -> true;
                    case FINALIZED, CANCELLED, FORFEITED -> false;
                };
        return open && !state.recorded() && !state.viewerPlays();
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

    private static PermissionActionsOnResource createTeamInstance(
            GameQuestion question, PolicyFacts facts, GameState state) {
        return teamInstance(question, PlaygroundResourceAction.CREATE, facts, List.of(), null);
    }

    private static PermissionActionsOnResource joinTeamInstance(
            GameQuestion question, PolicyFacts facts, GameState state) {
        return teamInstance(question, PlaygroundResourceAction.ADD_USER, facts, List.of(), state.viewerId());
    }

    private static PermissionActionsOnResource leave(GameQuestion question, PolicyFacts facts, GameState state) {
        return isSingles(state)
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
                STAT_RESOURCE_BY_SPORT.get(facts.sportType()),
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
