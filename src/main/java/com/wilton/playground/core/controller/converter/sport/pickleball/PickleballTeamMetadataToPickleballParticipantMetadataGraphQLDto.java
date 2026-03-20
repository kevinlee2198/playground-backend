package com.wilton.playground.core.controller.converter.sport.pickleball;

import com.wilton.playground.core.controller.dto.sport.pickleball.PickleballGameScoreGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.pickleball.PickleballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.domain.sport.PickleballTeamMetadata;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class PickleballTeamMetadataToPickleballParticipantMetadataGraphQLDto
        implements Converter<PickleballTeamMetadata, PickleballParticipantMetadataGraphQLDto> {

    private final PickleballGameScoreToPickleballGameScoreGraphQLDto gameScoreConverter =
            new PickleballGameScoreToPickleballGameScoreGraphQLDto();

    @Override
    public @Nullable PickleballParticipantMetadataGraphQLDto convert(PickleballTeamMetadata source) {
        List<PickleballGameScoreGraphQLDto> games =
                source.getGames().stream().map(gameScoreConverter::convert).toList();
        return new PickleballParticipantMetadataGraphQLDto(source.getGamesWon(), games);
    }
}
