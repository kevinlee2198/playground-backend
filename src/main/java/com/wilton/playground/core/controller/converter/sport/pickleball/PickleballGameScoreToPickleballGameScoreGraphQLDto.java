package com.wilton.playground.core.controller.converter.sport.pickleball;

import com.wilton.playground.core.controller.dto.sport.pickleball.PickleballGameScoreGraphQLDto;
import com.wilton.playground.core.domain.sport.PickleballGameScore;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class PickleballGameScoreToPickleballGameScoreGraphQLDto
        implements Converter<PickleballGameScore, PickleballGameScoreGraphQLDto> {
    @Override
    public @Nullable PickleballGameScoreGraphQLDto convert(PickleballGameScore source) {
        return new PickleballGameScoreGraphQLDto(source.getPointsScored());
    }
}
