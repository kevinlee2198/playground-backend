package com.wilton.playground.core.service;

import com.wilton.playground.common.shared.ScoreKind;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.domain.score.GameScoreResult;
import com.wilton.playground.core.domain.score.SideScore;
import com.wilton.playground.core.service.dto.SideScoreEntry;
import java.util.Collection;
import java.util.List;
import java.util.Map;

public interface GameScoreService {

    void saveLogged(SportType sportType, ParticipationType type, List<SideScoreEntry> bothSides);

    void saveTotals(Game lockedGame, Map<Long, Integer> totalsByTeamInstanceId);

    Map<Long, SideScore> scoresOf(ScoreKind kind, ParticipationType type, Collection<Long> sideIds);

    Map<Long, GameScoreResult> resultsOf(Collection<Long> gameIds);
}
