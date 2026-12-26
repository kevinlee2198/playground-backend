package com.wilton.playground.statistic.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.repository.AdvisoryLock;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.Action;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.GameWriteGate.GameParentLock;
import com.wilton.playground.statistic.domain.AbstractStatistic;
import com.wilton.playground.statistic.repository.AppliedStatsSaves;
import com.wilton.playground.statistic.repository.AppliedStatsSaves.AppliedStatsSave;
import com.wilton.playground.statistic.service.GameStatsService;
import com.wilton.playground.statistic.service.dto.RefusedStatChange;
import com.wilton.playground.statistic.service.dto.StatsChange;
import com.wilton.playground.statistic.service.dto.StatsSaveRequest;
import com.wilton.playground.statistic.service.dto.StatsSaveResult;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import java.time.Instant;
import java.util.ArrayList;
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
    private final GameParticipantService gameParticipantService;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final GameActions gameActions;
    private final GameWriteGate gameWriteGate;
    private final AdvisoryLock advisoryLock;
    private final AppliedStatsSaves appliedStatsSaves;
    private final GameStatsService gameStatsService;
    private final TransactionTemplate transaction;

    @Autowired
    StatisticSaver(
            GameService gameService,
            GameParticipantService gameParticipantService,
            PlaygroundUserRepository playgroundUserRepository,
            GameActions gameActions,
            GameWriteGate gameWriteGate,
            AdvisoryLock advisoryLock,
            AppliedStatsSaves appliedStatsSaves,
            GameStatsService gameStatsService,
            PlatformTransactionManager transactionManager) {
        this.gameService = gameService;
        this.gameParticipantService = gameParticipantService;
        this.playgroundUserRepository = playgroundUserRepository;
        this.gameActions = gameActions;
        this.gameWriteGate = gameWriteGate;
        this.advisoryLock = advisoryLock;
        this.appliedStatsSaves = appliedStatsSaves;
        this.gameStatsService = gameStatsService;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    <T extends AbstractStatistic> StatsSaveResult<T> save(
            StatisticCategory<T> category,
            StatsSaveRequest request,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        StatsSaveInputRules.requireValid(request);
        BlockedUserContext blocked = BlockedUserContext.orEmpty(blockedUserContext);
        Supplier<Optional<StatsSaveResult<T>>> attempt = () -> transaction.execute(status -> {
            Optional<StatsSaveResult<T>> result = saveInTransaction(category, request, principal, blocked);
            if (result.isEmpty()) {
                status.setRollbackOnly();
            }
            return result;
        });
        return attempt.get()
                .or(attempt)
                .orElseThrow(() -> new IllegalStateException("The request id of a statistics save stayed taken"));
    }

    private <T extends AbstractStatistic> Optional<StatsSaveResult<T>> saveInTransaction(
            StatisticCategory<T> category,
            StatsSaveRequest request,
            PlaygroundPrincipal principal,
            BlockedUserContext blocked) {
        Long gameId = request.gameId();
        List<Long> userIds =
                request.changes().stream().map(StatsChange::userId).sorted().toList();

        GameParentLock parentLock = gameWriteGate.lockParentsOf(Set.of(gameId));
        gameWriteGate.shareLockGames(Set.of(gameId));
        advisoryLock.lock(userIds.stream()
                .map(userId -> "stats:%s:%d:%d".formatted(category.resourceName(), gameId, userId))
                .toList());

        Game game = visibleGame(gameId, principal, blocked);
        Optional<AppliedStatsSave> applied = appliedStatsSaves.find(request.requestId());
        if (applied.isPresent()) {
            return Optional.of(repeated(category, applied.get(), gameId, userIds, principal, blocked));
        }
        parentLock.requireCovers(game);
        requireMayEnter(userIds, game, parentLock, principal);

        Map<Long, T> storedRows = storedRows(category, gameId, userIds).stream()
                .collect(Collectors.toMap(row -> row.getUser().getId(), Function.identity()));
        EditedRows<T> edited = editRows(category, game, request.changes(), storedRows, principal, blocked);
        List<T> saved = category.repository().saveAll(edited.rows());
        boolean firstToUseTheId = appliedStatsSaves.flushAndWaitToAdd(
                request.requestId(),
                new AppliedStatsSave(
                        gameId,
                        principal.id(),
                        category.resourceName(),
                        edited.refused().stream().map(StatisticSaver::recorded).toList()));
        if (!firstToUseTheId) {
            return Optional.empty();
        }
        appliedStatsSaves.forgetOldest();
        if (!saved.isEmpty()) {
            gameStatsService.pushChanged(gameId, category.statCategory());
        }
        return Optional.of(new StatsSaveResult<>(saved, edited.refused()));
    }

    private record EditedRows<T>(List<T> rows, List<RefusedStatChange> refused) {}

    private <T extends AbstractStatistic> EditedRows<T> editRows(
            StatisticCategory<T> category,
            Game game,
            List<StatsChange> changes,
            Map<Long, T> storedRows,
            PlaygroundPrincipal principal,
            BlockedUserContext blocked) {
        if (game.getSportType() != category.statCategory().sportType()) {
            throw new InvalidRequestException();
        }
        List<RefusedStatChange> refused = new ArrayList<>();
        List<T> rows = new ArrayList<>();
        Set<Long> userIds = changes.stream().map(StatsChange::userId).collect(Collectors.toSet());
        Map<Long, Boolean> inGame = gameParticipantService.areUsersInGame(userIds, game.getId(), principal);
        for (StatsChange change : changes) {
            Long userId = change.userId();
            if (!inGame.getOrDefault(userId, false) || blocked.isBlocked(userId)) {
                throw new InvalidRequestException();
            }
            boolean isStored = storedRows.containsKey(userId);
            T row = isStored ? storedRows.get(userId) : newRow(category, game, userId);
            refused.addAll(StatRowEdit.apply(category.sheet(), row, change));
            if (isStored || category.sheet().holdsAValue(row)) {
                rows.add(row);
            }
        }
        rows.sort(Comparator.comparing(row -> row.getUser().getId()));
        rows.forEach(StatisticSaver::raiseVersionEvenIfNothingChanged);
        return new EditedRows<>(rows, refused);
    }

    private <T extends AbstractStatistic> StatsSaveResult<T> repeated(
            StatisticCategory<T> category,
            AppliedStatsSave applied,
            Long gameId,
            List<Long> userIds,
            PlaygroundPrincipal principal,
            BlockedUserContext blocked) {
        if (!applied.gameId().equals(gameId)
                || !applied.saverId().equals(principal.id())
                || !applied.category().equals(category.resourceName())) {
            throw new InvalidRequestException();
        }
        List<Long> visibleUserIds =
                userIds.stream().filter(userId -> !blocked.isBlocked(userId)).toList();
        return new StatsSaveResult<>(
                storedRows(category, gameId, visibleUserIds),
                applied.refused().stream().map(StatisticSaver::refusedChange).toList());
    }

    private static <T extends AbstractStatistic> List<T> storedRows(
            StatisticCategory<T> category, Long gameId, List<Long> userIds) {
        return category.repository().findByGame_IdAndUser_IdInOrderByUser_IdAsc(gameId, userIds);
    }

    private static String recorded(RefusedStatChange refused) {
        return refused.userId() + ":" + refused.field();
    }

    private static RefusedStatChange refusedChange(String recorded) {
        String[] userIdAndField = recorded.split(":");
        return new RefusedStatChange(Long.valueOf(userIdAndField[0]), userIdAndField[1]);
    }

    private Game visibleGame(Long gameId, PlaygroundPrincipal principal, BlockedUserContext blocked) {
        return gameService.getGames(Set.of(gameId), Scrollable.unbounded(), principal, blocked).stream()
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("game", "id", gameId));
    }

    private void requireMayEnter(
            List<Long> userIds, Game game, GameParentLock parentLock, PlaygroundPrincipal principal) {
        GameQuestion anyRow = GameQuestion.ofGame(game.getId(), Action.ENTER_STATS);
        GameQuestion ownRow = GameQuestion.ofGame(game.getId(), Action.ENTER_OWN_STATS);
        boolean onlyTheOwnRow = userIds.equals(List.of(principal.id()));
        gameActions.require(onlyTheOwnRow ? Set.of(ownRow, anyRow) : Set.of(anyRow), game, parentLock, principal);
    }

    private <T extends AbstractStatistic> T newRow(StatisticCategory<T> category, Game game, Long userId) {
        T row = category.sheet().newRow().get();
        row.setGame(game);
        row.setUser(playgroundUserRepository.getReferenceById(userId));
        return row;
    }

    private static void raiseVersionEvenIfNothingChanged(AbstractStatistic row) {
        row.setLastModifiedDate(Instant.now());
    }
}
