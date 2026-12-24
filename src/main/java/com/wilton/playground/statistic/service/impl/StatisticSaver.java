package com.wilton.playground.statistic.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.InputViolation;
import com.wilton.playground.common.exception.InputViolationsException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.repository.AdvisoryLock;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.ResourceAttributeEnricher;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.ViolationCode;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameOwnershipResolver.GameOwnership;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameParticipantUserIdResolver;
import com.wilton.playground.core.service.GameResultPresence;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.GameWriteGate.GameParentLock;
import com.wilton.playground.core.service.GameWriteKind;
import com.wilton.playground.statistic.domain.AbstractStatistic;
import com.wilton.playground.statistic.repository.AppliedStatsSaves;
import com.wilton.playground.statistic.repository.AppliedStatsSaves.AppliedStatsSave;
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
import java.util.function.Consumer;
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
    private final PermissionService permissionService;
    private final GameParticipantUserIdResolver gameParticipantUserIdResolver;
    private final GameOwnershipResolver gameOwnershipResolver;
    private final GamePermissionPrincipals gamePermissionPrincipals;
    private final GameWriteGate gameWriteGate;
    private final GameResultPresence gameResultPresence;
    private final AdvisoryLock advisoryLock;
    private final AppliedStatsSaves appliedStatsSaves;
    private final TransactionTemplate transaction;

    @Autowired
    StatisticSaver(
            GameService gameService,
            GameParticipantService gameParticipantService,
            PlaygroundUserRepository playgroundUserRepository,
            PermissionService permissionService,
            GameParticipantUserIdResolver gameParticipantUserIdResolver,
            GameOwnershipResolver gameOwnershipResolver,
            GamePermissionPrincipals gamePermissionPrincipals,
            GameWriteGate gameWriteGate,
            GameResultPresence gameResultPresence,
            AdvisoryLock advisoryLock,
            AppliedStatsSaves appliedStatsSaves,
            PlatformTransactionManager transactionManager) {
        this.gameService = gameService;
        this.gameParticipantService = gameParticipantService;
        this.playgroundUserRepository = playgroundUserRepository;
        this.permissionService = permissionService;
        this.gameParticipantUserIdResolver = gameParticipantUserIdResolver;
        this.gameOwnershipResolver = gameOwnershipResolver;
        this.gamePermissionPrincipals = gamePermissionPrincipals;
        this.gameWriteGate = gameWriteGate;
        this.gameResultPresence = gameResultPresence;
        this.advisoryLock = advisoryLock;
        this.appliedStatsSaves = appliedStatsSaves;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    <T extends AbstractStatistic> StatsSaveResult<T> save(
            StatisticCategory<T> category,
            StatsSaveRequest request,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext,
            Consumer<List<T>> onSaved) {
        StatsSaveInputRules.requireValid(request);
        BlockedUserContext blocked = BlockedUserContext.orEmpty(blockedUserContext);
        Supplier<Optional<StatsSaveResult<T>>> attempt = () -> transaction.execute(status -> {
            Optional<StatsSaveResult<T>> result = saveInTransaction(category, request, principal, blocked, onSaved);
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
            BlockedUserContext blocked,
            Consumer<List<T>> onSaved) {
        Long gameId = request.gameId();
        List<Long> userIds =
                request.changes().stream().map(StatsChange::userId).sorted().toList();

        GameParentLock parentLock = gameWriteGate.lockParentsOf(Set.of(gameId));
        gameWriteGate.shareLockGames(Set.of(gameId));
        boolean resultReported =
                gameResultPresence.gameIdsWithResult(Set.of(gameId)).contains(gameId);
        advisoryLock.lock(userIds.stream()
                .map(userId -> "stats:%s:%d:%d".formatted(category.resourceName(), gameId, userId))
                .toList());

        Game game = visibleGame(gameId, principal, blocked);
        Optional<AppliedStatsSave> applied = appliedStatsSaves.find(request.requestId());
        if (applied.isPresent()) {
            return Optional.of(repeated(category, applied.get(), gameId, userIds, principal, blocked));
        }
        parentLock.requireCovers(game);

        Map<Long, T> storedRows = storedRows(category, gameId, userIds).stream()
                .collect(Collectors.toMap(row -> row.getUser().getId(), Function.identity()));
        requireAllowed(category, game, resultReported, userIds, storedRows, principal);
        parentLock.requireWritable(gameId, GameWriteKind.STATS);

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
            onSaved.accept(saved);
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
        List<InputViolation> violations = new ArrayList<>();
        List<RefusedStatChange> refused = new ArrayList<>();
        List<T> rows = new ArrayList<>();
        if (game.getSportType() != category.sportType()) {
            violations.add(new InputViolation(StatsInputPaths.GAME_ID, ViolationCode.WRONG_SPORT));
        }
        Set<Long> userIds = changes.stream().map(StatsChange::userId).collect(Collectors.toSet());
        Map<Long, Boolean> inGame = gameParticipantService.areUsersInGame(userIds, game.getId(), principal);
        for (int index = 0; index < changes.size(); index++) {
            StatsChange change = changes.get(index);
            Long userId = change.userId();
            if (!inGame.getOrDefault(userId, false) || blocked.isBlocked(userId)) {
                violations.add(new InputViolation(StatsInputPaths.row(index), ViolationCode.NOT_PART_OF_TARGET));
                continue;
            }
            boolean isStored = storedRows.containsKey(userId);
            T row = isStored ? storedRows.get(userId) : newRow(category, game, userId);
            StatRowEdit<T> edit = StatRowEdit.apply(category.sheet(), row, change, index);
            refused.addAll(edit.refused());
            violations.addAll(edit.violations());
            if (isStored || category.sheet().holdsAValue(row)) {
                rows.add(row);
            }
        }
        if (!violations.isEmpty()) {
            throw new InputViolationsException(violations);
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
            throw new InputViolationsException(
                    List.of(new InputViolation(StatsInputPaths.REQUEST_ID, ViolationCode.REQUEST_ID_REUSED)));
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

    private <T extends AbstractStatistic> void requireAllowed(
            StatisticCategory<T> category,
            Game game,
            boolean resultReported,
            List<Long> userIds,
            Map<Long, T> storedRows,
            PlaygroundPrincipal principal) {
        Set<Long> participantUserIds = gameParticipantUserIdResolver.resolveParticipantUserIds(game.getId());
        GameOwnership ownership = gameOwnershipResolver.resolve(game.getId());
        PermissionPrincipal permissionPrincipal = gamePermissionPrincipals.build(principal);
        for (Long userId : userIds) {
            T storedRow = storedRows.get(userId);
            canUserPerformActionStrict(
                    permissionService,
                    permissionPrincipal,
                    category.resourceName(),
                    storedRow,
                    storedRow == null ? PlaygroundResourceAction.CREATE : PlaygroundResourceAction.UPDATE,
                    statisticEnricher(game, ownership, participantUserIds, userId, resultReported));
        }
    }

    private static ResourceAttributeEnricher statisticEnricher(
            Game game,
            GameOwnership ownership,
            Set<Long> participantUserIds,
            Long targetUserId,
            boolean resultReported) {
        return ResourceAttributeEnrichers.withGameScope(
                ResourceAttributeEnrichers.statisticContext(
                        ownership.ownerId(),
                        ownership.editorIds(),
                        List.copyOf(participantUserIds),
                        game.getGameStatus().name(),
                        resultReported,
                        game.getStatEntryMode().name(),
                        targetUserId),
                game.getGroupId(),
                game.getLeagueId());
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
