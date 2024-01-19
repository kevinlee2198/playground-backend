package com.wilton.playground.api.graphql.game.converter;

import com.wilton.playground.api.graphql.game.dto.PointBasedScoreGraphQLDto;
import com.wilton.playground.api.graphql.game.dto.ScoreGraphQLDto;
import com.wilton.playground.game.statistic.service.dto.AbstractScore;
import com.wilton.playground.game.statistic.service.dto.PointBasedScore;
import org.springframework.core.convert.converter.Converter;

public class AbstractScoreToScoreGraphQLDto implements Converter<AbstractScore, ScoreGraphQLDto> {
    @Override
    public ScoreGraphQLDto convert(AbstractScore source) {
        if (source instanceof PointBasedScore) {
            return convertPointBasedScore((PointBasedScore) source);
        } else {
            throw new IllegalArgumentException("Score is not supported");
        }
    }

    private PointBasedScoreGraphQLDto convertPointBasedScore(PointBasedScore source) {
        PointBasedScoreGraphQLDto destination = new PointBasedScoreGraphQLDto();
        destination.setScore(source.score());
        return destination;
    }
}
