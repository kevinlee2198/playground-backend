package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.sport.TennisParticipantMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.TennisSetScoreGraphQLDto;
import com.wilton.playground.core.domain.TennisIndividualMetadata;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class TennisIndividualMetadataToTennisParticipantMetadataGraphQLDto
        implements Converter<TennisIndividualMetadata, TennisParticipantMetadataGraphQLDto> {

    private final TennisSetScoreToTennisSetScoreGraphQLDto setScoreConverter =
            new TennisSetScoreToTennisSetScoreGraphQLDto();

    // todo
    @Override
    public @Nullable TennisParticipantMetadataGraphQLDto convert(TennisIndividualMetadata source) {
        TennisParticipantMetadataGraphQLDto destination = new TennisParticipantMetadataGraphQLDto();
        destination.setSetsWon(source.getSetsWon());
        List<TennisSetScoreGraphQLDto> sets =
                source.getSets().stream().map(setScoreConverter::convert).toList();
        destination.setSets(sets);
        return destination;
    }
}
