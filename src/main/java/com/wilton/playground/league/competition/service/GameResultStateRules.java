package com.wilton.playground.league.competition.service;

import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.league.competition.domain.GameResult;
import org.jspecify.annotations.Nullable;

public final class GameResultStateRules {

    private GameResultStateRules() {}

    public static boolean isReportableStatus(GameStatus status) {
        return status == GameStatus.SCHEDULED || status == GameStatus.IN_PROGRESS || status == GameStatus.COMPLETE;
    }

    public static boolean canConfirm(GameStatus status, @Nullable GameResult row) {
        return isReportableStatus(status) && row != null && row.getConfirmedAt() == null;
    }

    public static boolean canDispute(GameStatus status, @Nullable GameResult row) {
        return canConfirm(status, row);
    }

    public static boolean canVoid(GameStatus status, @Nullable GameResult row) {
        return status == GameStatus.FINALIZED
                && row != null
                && row.getConfirmedAt() != null
                && row.getForfeitWinnerTeamInstanceId() == null;
    }

    public static boolean canForfeit(GameStatus status, @Nullable GameResult row) {
        return isReportableStatus(status) && (row == null || row.getConfirmedAt() == null);
    }

    public static boolean canReschedule(GameStatus status) {
        return status == GameStatus.SCHEDULED;
    }

    public static boolean canReport(GameStatus status, @Nullable GameResult row) {
        return isReportableStatus(status) && row == null;
    }
}
