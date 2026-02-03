package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.sport.TennisSetScoreGraphQLDto;
import com.wilton.playground.core.domain.TennisSetScore;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class TennisSetScoreToTennisSetScoreGraphQLDto implements Converter<TennisSetScore, TennisSetScoreGraphQLDto> {
    @Override
    public @Nullable TennisSetScoreGraphQLDto convert(TennisSetScore source) {
        TennisSetScoreGraphQLDto destination = new TennisSetScoreGraphQLDto();
        destination.setGamesWon(source.getGamesWon());
        destination.setTiebreakPoints(source.getTiebreakPoints());
        return destination;
    }
}
