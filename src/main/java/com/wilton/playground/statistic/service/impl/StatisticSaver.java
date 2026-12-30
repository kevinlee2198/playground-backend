package com.wilton.playground.statistic.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.repository.AdvisoryLock;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameAthlete;
import com.wilton.playground.core.service.GameAction;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.GameSideService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.GameWriteGate.GameParentLock;
import com.wilton.playground.statistic.domain.AbstractStatistic;
import com.wilton.playground.statistic.repository.AppliedStatsSaves;
import com.wilton.playground.statistic.repository.AppliedStatsSaves.AppliedStatsSave;
import com.wilton.playground.statistic.service.GameStatsService;
import com.wilton.playground.statistic.service.dto.StatsChange;
import com.wilton.playground.statistic.service.dto.StatsSaveRequest;
import com.wilton.playground.user.service.PersonDisplay;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Component
class StatisticSaver {

    private final GameService gameService;
    private final GameSideService gameSideService;
    private final GameActions gameActions;
    private final GameWriteGate gameWriteGate;
    private final AdvisoryLock advisoryLock;
    private final AppliedStatsSaves appliedStatsSaves;
    private final GameStatsService gameStatsService;
    private final TransactionTemplate transaction;

    @Autowired
    StatisticSaver(
            GameService gameService,
            GameSideService gameSideService,
            GameActions gameActions,
            GameWriteGate gameWriteGate,
            AdvisoryLock advisoryLock,
            AppliedStatsSaves appliedStatsSaves,
            GameStatsService gameStatsService,
            PlatformTransactionManager transactionManager) {
        this.gameService = gameService;
        this.gameSideService = gameSideService;
        this.gameActions = gameActions;
        this.gameWriteGate = gameWriteGate;
        this.advisoryLock = advisoryLock;
        this.appliedStatsSaves = appliedStatsSaves;
        this.gameStatsService = gameStatsService;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    <T extends AbstractStatistic> List<T> save(
            StatisticCategory<T> category,
            StatsSaveRequest request,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        StatsSaveInputRules.requireValid(request);
        BlockedUserContext blocked = BlockedUserContext.orEmpty(blockedUserContext);
        Supplier<Optional<List<T>>> attempt = () -> transaction.execute(status -> {
            Optional<List<T>> rows = saveInTransaction(category, request, principal, blocked);
            if (rows.isEmpty()) {
                status.setRollbackOnly();
            }
            return rows;
        });
        return attempt.get()
                .or(attempt)
                .orElseThrow(() -> new IllegalStateException("The request id of a statistics save stayed taken"));
    }

    private <T extends AbstractStatistic> Optional<List<T>> saveInTransaction(
            StatisticCategory<T> category,
            StatsSaveRequest request,
            PlaygroundPrincipal principal,
            BlockedUserContext blocked) {
        Long gameId = request.gameId();
        List<Long> userIds = request.changes().stream().map(StatsChange::userId).toList();

        GameParentLock parentLock = gameWriteGate.lockParentsOf(Set.of(gameId));
        gameWriteGate.shareLockGames(Set.of(gameId));
        Map<Long, GameAthlete> athletes = athletesByAccount(gameId, userIds);
        advisoryLock.lock(athletes.values().stream()
                .map(athlete -> "stats:%s:%d".formatted(category.statCategory(), athlete.getId()))
                .toList());

        Game game = visibleGame(gameId, principal);
        Optional<AppliedStatsSave> applied = appliedStatsSaves.find(request.requestId());
        if (applied.isPresent()) {
            return Optional.of(repeated(category, applied.get(), gameId, athletes, principal, blocked));
        }
        parentLock.requireCovers(game);
        requireMayEnter(userIds, game, parentLock, principal);

        Map<Long, T> storedRows = storedRows(category, athletes.values()).stream()
                .collect(Collectors.toMap(row -> row.getAthlete().getId(), Function.identity()));
        List<T> edited = editRows(category, game, request.changes(), athletes, storedRows, blocked);
        List<T> saved = category.repository().saveAll(edited);
        boolean firstToUseTheId = appliedStatsSaves.flushAndWaitToAdd(
                request.requestId(), new AppliedStatsSave(gameId, principal.id(), category.statCategory()));
        if (!firstToUseTheId) {
            return Optional.empty();
        }
        appliedStatsSaves.forgetOldest();
        if (!saved.isEmpty()) {
            gameStatsService.pushChanged(gameId, category.statCategory());
        }
        return Optional.of(saved);
    }

    private <T extends AbstractStatistic> List<T> editRows(
            StatisticCategory<T> category,
            Game game,
            List<StatsChange> changes,
            Map<Long, GameAthlete> athletes,
            Map<Long, T> storedRows,
            BlockedUserContext blocked) {
        if (game.getSportType() != category.statCategory().sportType()) {
            throw new InvalidRequestException();
        }
        List<T> rows = new ArrayList<>();
        for (StatsChange change : changes) {
            GameAthlete athlete = athletes.get(change.userId());
            if (athlete == null || blocked.isBlocked(change.userId())) {
                throw new InvalidRequestException();
            }
            boolean isStored = storedRows.containsKey(athlete.getId());
            T row = isStored ? storedRows.get(athlete.getId()) : newRow(category, athlete);
            StatRowEdit.apply(category.sheet(), row, change);
            if (isStored || category.sheet().holdsAValue(row)) {
                rows.add(row);
            }
        }
        rows.sort(Comparator.comparing(row -> row.getAthlete().getId()));
        rows.forEach(StatisticSaver::raiseVersionEvenIfNothingChanged);
        return rows;
    }

    private <T extends AbstractStatistic> List<T> repeated(
            StatisticCategory<T> category,
            AppliedStatsSave applied,
            Long gameId,
            Map<Long, GameAthlete> athletes,
            PlaygroundPrincipal principal,
            BlockedUserContext blocked) {
        if (!applied.gameId().equals(gameId)
                || !applied.saverId().equals(principal.id())
                || applied.category() != category.statCategory()) {
            throw new InvalidRequestException();
        }
        return storedRows(
                category,
                PersonDisplay.shown(athletes.keySet(), blocked).stream()
                        .map(athletes::get)
                        .toList());
    }

    private Map<Long, GameAthlete> athletesByAccount(Long gameId, List<Long> userIds) {
        return gameSideService.getAthletesOfGame(gameId).stream()
                .filter(athlete -> athlete.getPerson().getUserId() != null)
                .filter(athlete -> userIds.contains(athlete.getPerson().getUserId()))
                .collect(Collectors.toMap(athlete -> athlete.getPerson().getUserId(), Function.identity()));
    }

    private static <T extends AbstractStatistic> List<T> storedRows(
            StatisticCategory<T> category, Collection<GameAthlete> athletes) {
        return category.repository()
                .findByAthlete_IdInOrderByAthlete_IdAsc(
                        athletes.stream().map(GameAthlete::getId).collect(Collectors.toSet()));
    }

    private Game visibleGame(Long gameId, PlaygroundPrincipal principal) {
        return gameService.getGames(Set.of(gameId), Scrollable.unbounded(), principal).stream()
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("game", "id", gameId));
    }

    private void requireMayEnter(
            List<Long> userIds, Game game, GameParentLock parentLock, PlaygroundPrincipal principal) {
        GameQuestion anyRow = GameQuestion.ofGame(game.getId(), GameAction.ENTER_STATS);
        GameQuestion ownRow = GameQuestion.ofGame(game.getId(), GameAction.ENTER_OWN_STATS);
        boolean onlyTheOwnRow = userIds.equals(List.of(principal.id()));
        gameActions.require(onlyTheOwnRow ? Set.of(ownRow, anyRow) : Set.of(anyRow), game, parentLock, principal);
    }

    private static <T extends AbstractStatistic> T newRow(StatisticCategory<T> category, GameAthlete athlete) {
        T row = category.sheet().newRow().get();
        row.setAthlete(athlete);
        return row;
    }

    private static void raiseVersionEvenIfNothingChanged(AbstractStatistic row) {
        row.setLastModifiedDate(Instant.now());
    }
}
