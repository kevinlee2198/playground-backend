package com.wilton.playground.league.competition.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.league.competition.domain.GameResult;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class GameResultStateRulesTest {

    private static final Set<GameStatus> REPORTABLE =
            EnumSet.of(GameStatus.SCHEDULED, GameStatus.IN_PROGRESS, GameStatus.COMPLETE);

    private static GameResult unconfirmedRow() {
        GameResult row = new GameResult();
        row.setReportedAt(Instant.parse("2026-06-01T20:00:00Z"));
        return row;
    }

    private static GameResult confirmedRow() {
        GameResult row = unconfirmedRow();
        row.setConfirmedAt(Instant.parse("2026-06-02T10:00:00Z"));
        return row;
    }

    private static GameResult forfeitRow() {
        GameResult row = confirmedRow();
        row.setForfeitWinnerTeamInstanceId(7L);
        return row;
    }

    @ParameterizedTest
    @EnumSource(GameStatus.class)
    void isReportableStatus_trueOnlyForOpenStatuses(GameStatus status) {
        assertThat(GameResultStateRules.isReportableStatus(status)).isEqualTo(REPORTABLE.contains(status));
    }

    @ParameterizedTest
    @EnumSource(GameStatus.class)
    void canConfirmAndCanDispute_reportableStatusWithUnconfirmedRow(GameStatus status) {
        boolean expected = REPORTABLE.contains(status);

        assertThat(GameResultStateRules.canConfirm(status, unconfirmedRow())).isEqualTo(expected);
        assertThat(GameResultStateRules.canDispute(status, unconfirmedRow())).isEqualTo(expected);
        assertThat(GameResultStateRules.canConfirm(status, confirmedRow())).isFalse();
        assertThat(GameResultStateRules.canDispute(status, confirmedRow())).isFalse();
        assertThat(GameResultStateRules.canConfirm(status, null)).isFalse();
        assertThat(GameResultStateRules.canDispute(status, null)).isFalse();
    }

    @ParameterizedTest
    @EnumSource(GameStatus.class)
    void canVoid_onlyFinalizedWithConfirmedNonForfeitRow(GameStatus status) {
        assertThat(GameResultStateRules.canVoid(status, confirmedRow())).isEqualTo(status == GameStatus.FINALIZED);
        assertThat(GameResultStateRules.canVoid(status, unconfirmedRow())).isFalse();
        assertThat(GameResultStateRules.canVoid(status, forfeitRow())).isFalse();
        assertThat(GameResultStateRules.canVoid(status, null)).isFalse();
    }

    @ParameterizedTest
    @EnumSource(GameStatus.class)
    void canForfeit_reportableStatusWithNoRowOrUnconfirmedRow(GameStatus status) {
        boolean expected = REPORTABLE.contains(status);

        assertThat(GameResultStateRules.canForfeit(status, null)).isEqualTo(expected);
        assertThat(GameResultStateRules.canForfeit(status, unconfirmedRow())).isEqualTo(expected);
        assertThat(GameResultStateRules.canForfeit(status, confirmedRow())).isFalse();
    }

    @ParameterizedTest
    @EnumSource(GameStatus.class)
    void canReport_reportableStatusWithNoRow(GameStatus status) {
        assertThat(GameResultStateRules.canReport(status, null)).isEqualTo(REPORTABLE.contains(status));
        assertThat(GameResultStateRules.canReport(status, unconfirmedRow())).isFalse();
        assertThat(GameResultStateRules.canReport(status, confirmedRow())).isFalse();
    }

    @Test
    void isReportableStatus_excludesTerminalStatuses() {
        assertThat(GameResultStateRules.isReportableStatus(GameStatus.CANCELLED))
                .isFalse();
        assertThat(GameResultStateRules.isReportableStatus(GameStatus.FORFEITED))
                .isFalse();
        assertThat(GameResultStateRules.isReportableStatus(GameStatus.FINALIZED))
                .isFalse();
    }
}
