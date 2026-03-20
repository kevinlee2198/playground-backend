package com.wilton.playground.core.controller.converter.sport.tennis;

import com.wilton.playground.core.controller.dto.sport.tennis.TennisSetScoreGraphQLDto;
import com.wilton.playground.core.domain.sport.TennisSetScore;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class TennisSetScoreToTennisSetScoreGraphQLDto implements Converter<TennisSetScore, TennisSetScoreGraphQLDto> {
    @Override
    public @Nullable TennisSetScoreGraphQLDto convert(TennisSetScore source) {
        return new TennisSetScoreGraphQLDto(source.getGamesWon(), source.getTiebreakPoints());
    }
}
