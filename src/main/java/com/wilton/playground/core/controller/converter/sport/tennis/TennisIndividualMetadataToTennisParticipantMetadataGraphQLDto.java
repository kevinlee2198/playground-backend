package com.wilton.playground.core.controller.converter.sport.tennis;

import com.wilton.playground.core.controller.dto.sport.tennis.TennisParticipantMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.tennis.TennisSetScoreGraphQLDto;
import com.wilton.playground.core.domain.sport.TennisIndividualMetadata;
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
        List<TennisSetScoreGraphQLDto> sets =
                source.getSets().stream().map(setScoreConverter::convert).toList();
        return new TennisParticipantMetadataGraphQLDto(source.getSetsWon(), sets);
    }
}
