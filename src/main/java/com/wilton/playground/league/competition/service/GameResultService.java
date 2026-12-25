package com.wilton.playground.league.competition.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.league.competition.domain.GameResult;
import com.wilton.playground.league.competition.service.dto.ConfirmedGameResult;
import com.wilton.playground.league.competition.service.dto.ReportWithScoreInput;

public interface GameResultService {

    GameResult report(Long gameId, PlaygroundPrincipal principal);

    GameResult reportWithScore(Long gameId, ReportWithScoreInput scores, PlaygroundPrincipal principal);

    ConfirmedGameResult confirm(Long gameId, PlaygroundPrincipal principal);

    Game dispute(Long gameId, String note, PlaygroundPrincipal principal);

    Game voidResult(Long gameId, String reason, PlaygroundPrincipal principal);
}
