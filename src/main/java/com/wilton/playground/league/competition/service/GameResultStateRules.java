package com.wilton.playground.league.competition.service;

import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.league.competition.domain.GameResult;
import org.jspecify.annotations.Nullable;

/**
 * The pure state predicates behind result actions: which game statuses accept a report, and which actions are
 * legal for a given game status and result row. Services enforce them and the viewer capability flags reuse them,
 * so the two cannot drift. A {@code null} row means no result is recorded.
 */
public final class GameResultStateRules {

    private GameResultStateRules() {}

    /** SCHEDULED, IN_PROGRESS and COMPLETE; CANCELLED, FORFEITED and FINALIZED accept no report or confirm. */
    public static boolean isReportableStatus(GameStatus status) {
        return status == GameStatus.SCHEDULED || status == GameStatus.IN_PROGRESS || status == GameStatus.COMPLETE;
    }

    public static boolean canConfirm(GameStatus status, @Nullable GameResult row) {
        return isReportableStatus(status) && row != null && row.getConfirmedAt() == null;
    }

    public static boolean canDispute(GameStatus status, @Nullable GameResult row) {
        return canConfirm(status, row);
    }

    /** A confirmed, non-forfeit result on a FINALIZED game. */
    public static boolean canVoid(GameStatus status, @Nullable GameResult row) {
        return status == GameStatus.FINALIZED
                && row != null
                && row.getConfirmedAt() != null
                && row.getForfeitWinnerTeamInstanceId() == null;
    }

    public static boolean canForfeit(GameStatus status, @Nullable GameResult row) {
        return isReportableStatus(status) && (row == null || row.getConfirmedAt() == null);
    }

    /** Only a SCHEDULED game can move to a new start date. */
    public static boolean canReschedule(GameStatus status) {
        return status == GameStatus.SCHEDULED;
    }

    public static boolean canReport(GameStatus status, @Nullable GameResult row) {
        return isReportableStatus(status) && row == null;
    }
}
