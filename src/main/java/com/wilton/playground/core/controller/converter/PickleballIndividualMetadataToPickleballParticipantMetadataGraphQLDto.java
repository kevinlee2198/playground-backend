package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.sport.PickleballGameScoreGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.PickleballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.domain.PickleballIndividualMetadata;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class PickleballIndividualMetadataToPickleballParticipantMetadataGraphQLDto
        implements Converter<PickleballIndividualMetadata, PickleballParticipantMetadataGraphQLDto> {

    private final PickleballGameScoreToPickleballGameScoreGraphQLDto gameScoreConverter =
            new PickleballGameScoreToPickleballGameScoreGraphQLDto();

    @Override
    public @Nullable PickleballParticipantMetadataGraphQLDto convert(PickleballIndividualMetadata source) {
        List<PickleballGameScoreGraphQLDto> games =
                source.getGames().stream().map(gameScoreConverter::convert).toList();
        return new PickleballParticipantMetadataGraphQLDto(source.getGamesWon(), games);
    }
}
