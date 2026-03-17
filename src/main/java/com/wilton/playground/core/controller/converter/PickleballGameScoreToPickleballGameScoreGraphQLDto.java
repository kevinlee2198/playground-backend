package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.sport.PickleballGameScoreGraphQLDto;
import com.wilton.playground.core.domain.PickleballGameScore;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class PickleballGameScoreToPickleballGameScoreGraphQLDto
        implements Converter<PickleballGameScore, PickleballGameScoreGraphQLDto> {
    @Override
    public @Nullable PickleballGameScoreGraphQLDto convert(PickleballGameScore source) {
        return new PickleballGameScoreGraphQLDto(source.getPointsScored());
    }
}
