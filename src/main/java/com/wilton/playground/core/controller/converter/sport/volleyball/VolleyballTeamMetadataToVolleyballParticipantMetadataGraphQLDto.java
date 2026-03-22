package com.wilton.playground.core.controller.converter.sport.volleyball;

import com.wilton.playground.core.controller.dto.sport.volleyball.VolleyballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.volleyball.VolleyballSetScoreGraphQLDto;
import com.wilton.playground.core.domain.sport.VolleyballTeamMetadata;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class VolleyballTeamMetadataToVolleyballParticipantMetadataGraphQLDto
        implements Converter<VolleyballTeamMetadata, VolleyballParticipantMetadataGraphQLDto> {

    private final VolleyballSetScoreToVolleyballSetScoreGraphQLDto setScoreConverter =
            new VolleyballSetScoreToVolleyballSetScoreGraphQLDto();

    @Override
    public @Nullable VolleyballParticipantMetadataGraphQLDto convert(VolleyballTeamMetadata source) {
        List<VolleyballSetScoreGraphQLDto> sets =
                source.getSets().stream().map(setScoreConverter::convert).toList();
        return new VolleyballParticipantMetadataGraphQLDto(source.getSetsWon(), sets);
    }
}
