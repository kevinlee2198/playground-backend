package com.wilton.playground.league.competition.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.league.competition.domain.GameResult;
import com.wilton.playground.league.competition.domain.GameResultAudit;
import com.wilton.playground.league.competition.domain.GameResultAuditAction;
import com.wilton.playground.league.competition.repository.GameResultAuditRepository;
import com.wilton.playground.league.competition.repository.GameResultRepository;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class GameResultScoreEditAuditHookTest {

    private static final Long GAME_ID = 10L;
    private static final Long ACTOR_ID = 7L;
    private static final Long HOME = 100L;
    private static final Long AWAY = 200L;

    @Mock
    private GameResultRepository gameResultRepository;

    @Mock
    private GameResultAuditRepository gameResultAuditRepository;

    private GameResultScoreEditAuditHook hook;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        hook = new GameResultScoreEditAuditHook(gameResultRepository, gameResultAuditRepository);
    }

    private GameResult confirmedRow() {
        GameResult row = new GameResult();
        row.setId(GAME_ID);
        row.setReportedById(1L);
        row.setReportedAt(Instant.parse("2026-01-01T00:00:00Z"));
        row.setConfirmedById(2L);
        row.setConfirmedAt(Instant.parse("2026-01-01T01:00:00Z"));
        return row;
    }

    @Nested
    class NoAudit {

        @Test
        void rowMissing() {
            when(gameResultRepository.findById(GAME_ID)).thenReturn(Optional.empty());

            hook.afterTeamScoreEdit(GAME_ID, ACTOR_ID, Map.of(HOME, 3, AWAY, 1), Map.of(HOME, 0, AWAY, 1));

            verify(gameResultAuditRepository, never()).save(any());
        }

        @Test
        void unconfirmedRow() {
            GameResult row = confirmedRow();
            row.setConfirmedAt(null);
            row.setConfirmedById(null);
            when(gameResultRepository.findById(GAME_ID)).thenReturn(Optional.of(row));

            hook.afterTeamScoreEdit(GAME_ID, ACTOR_ID, Map.of(HOME, 3, AWAY, 1), Map.of(HOME, 0, AWAY, 1));

            verify(gameResultAuditRepository, never()).save(any());
        }

        @Test
        void forfeitRow() {
            GameResult row = confirmedRow();
            row.setForfeitWinnerTeamInstanceId(HOME);
            when(gameResultRepository.findById(GAME_ID)).thenReturn(Optional.of(row));

            hook.afterTeamScoreEdit(GAME_ID, ACTOR_ID, Map.of(HOME, 3, AWAY, 1), Map.of(HOME, 0, AWAY, 1));

            verify(gameResultAuditRepository, never()).save(any());
        }
    }

    @Nested
    class Audit {

        @Test
        void winnerFlips_snapshotHasBeforeAfterScoresAndWinners() {
            when(gameResultRepository.findById(GAME_ID)).thenReturn(Optional.of(confirmedRow()));

            hook.afterTeamScoreEdit(GAME_ID, ACTOR_ID, Map.of(HOME, 3, AWAY, 1), Map.of(HOME, 0, AWAY, 1));

            GameResultAudit audit = savedAudit();
            assertThat(audit.getGameId()).isEqualTo(GAME_ID);
            assertThat(audit.getAction()).isEqualTo(GameResultAuditAction.SCORE_EDIT);
            assertThat(audit.getActorId()).isEqualTo(ACTOR_ID);
            assertThat(audit.getReason()).isNull();
            assertThat(audit.getWinnerTeamInstanceId()).isEqualTo(AWAY);
            assertThat(audit.getSnapshot())
                    .containsEntry("scoresBefore", Map.of("100", 3, "200", 1))
                    .containsEntry("scoresAfter", Map.of("100", 0, "200", 1))
                    .containsEntry("winnerBefore", HOME)
                    .containsEntry("winnerAfter", AWAY);
        }

        @Test
        void aTie_isRecordedWithoutAWinner() {
            when(gameResultRepository.findById(GAME_ID)).thenReturn(Optional.of(confirmedRow()));

            hook.afterTeamScoreEdit(GAME_ID, ACTOR_ID, Map.of(HOME, 3, AWAY, 1), Map.of(HOME, 1, AWAY, 1));

            GameResultAudit audit = savedAudit();
            assertThat(audit.getWinnerTeamInstanceId()).isNull();
            assertThat(audit.getSnapshot())
                    .containsEntry("scoresAfter", Map.of("100", 1, "200", 1))
                    .containsEntry("winnerBefore", HOME)
                    .doesNotContainKey("winnerAfter");
        }

        @Test
        void aTieCorrectedToAWin_isRecordedWithTheNewWinner() {
            when(gameResultRepository.findById(GAME_ID)).thenReturn(Optional.of(confirmedRow()));

            hook.afterTeamScoreEdit(GAME_ID, ACTOR_ID, Map.of(HOME, 1, AWAY, 1), Map.of(HOME, 2, AWAY, 1));

            GameResultAudit audit = savedAudit();
            assertThat(audit.getWinnerTeamInstanceId()).isEqualTo(HOME);
            assertThat(audit.getSnapshot())
                    .containsEntry("scoresBefore", Map.of("100", 1, "200", 1))
                    .containsEntry("winnerAfter", HOME)
                    .doesNotContainKey("winnerBefore");
        }

        @Test
        void onlyOneTeamHadAScore_noWinnerBefore() {
            when(gameResultRepository.findById(GAME_ID)).thenReturn(Optional.of(confirmedRow()));

            hook.afterTeamScoreEdit(GAME_ID, ACTOR_ID, Map.of(HOME, 3), Map.of(HOME, 3, AWAY, 1));

            assertThat(savedAudit().getSnapshot())
                    .containsEntry("scoresBefore", Map.of("100", 3))
                    .containsEntry("winnerAfter", HOME)
                    .doesNotContainKey("winnerBefore");
        }

        private GameResultAudit savedAudit() {
            ArgumentCaptor<GameResultAudit> captor = ArgumentCaptor.forClass(GameResultAudit.class);
            verify(gameResultAuditRepository).save(captor.capture());
            return captor.getValue();
        }
    }
}
