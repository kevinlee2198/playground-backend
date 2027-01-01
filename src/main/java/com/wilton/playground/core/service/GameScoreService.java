package com.wilton.playground.core.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.ScoreKind;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.score.GameScoreResult;
import com.wilton.playground.core.domain.score.SideScore;
import com.wilton.playground.core.service.dto.SaveGameScoreRequest;
import com.wilton.playground.core.service.dto.SideScoreEntry;
import java.util.Collection;
import java.util.List;
import java.util.Map;

public interface GameScoreService {

    Game saveGameScore(SaveGameScoreRequest request, PlaygroundPrincipal principal);

    void saveLogged(SportType sportType, List<SideScoreEntry> bothSides);

    void saveTotals(Game lockedGame, Map<Long, Integer> totalsBySideId);

    Map<Long, Integer> totalsOf(Game game, Collection<Long> sideIds);

    void deleteScores(Game lockedGame, Collection<Long> sideIds);

    Map<Long, SideScore> scoresOf(ScoreKind kind, Collection<Long> sideIds);

    Map<Long, GameScoreResult> resultsOf(Collection<Long> gameIds);
}
