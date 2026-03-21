package com.wilton.playground.core.controller.converter.sport.volleyball;

import com.wilton.playground.core.controller.dto.sport.volleyball.VolleyballSetScoreGraphQLDto;
import com.wilton.playground.core.domain.sport.VolleyballSetScore;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class VolleyballSetScoreToVolleyballSetScoreGraphQLDto
        implements Converter<VolleyballSetScore, VolleyballSetScoreGraphQLDto> {
    @Override
    public @Nullable VolleyballSetScoreGraphQLDto convert(VolleyballSetScore source) {
        return new VolleyballSetScoreGraphQLDto(source.getPointsScored());
    }
}
