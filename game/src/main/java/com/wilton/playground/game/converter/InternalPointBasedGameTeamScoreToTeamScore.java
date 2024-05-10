package com.wilton.playground.game.converter;

import com.wilton.playground.domain.statistic.basketball.InternalPointBasedGameTeamScore;
import com.wilton.playground.game.statistic.service.dto.GameTeamScore;
import com.wilton.playground.game.statistic.service.dto.PointBasedScore;
import org.springframework.core.convert.converter.Converter;

public class InternalPointBasedGameTeamScoreToTeamScore implements Converter<InternalPointBasedGameTeamScore, GameTeamScore> {
    @Override
    public GameTeamScore convert(InternalPointBasedGameTeamScore source) {
        return new GameTeamScore(
                source.gameId(),
                source.teamInstanceId(),
                new PointBasedScore(source.points() == null ? null : Math.toIntExact(source.points())));
    }
}
