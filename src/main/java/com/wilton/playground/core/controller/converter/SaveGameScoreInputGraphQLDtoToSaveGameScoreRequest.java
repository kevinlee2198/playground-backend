package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.SaveGameScoreInputGraphQLDto;
import com.wilton.playground.core.service.dto.SaveGameScoreRequest;
import com.wilton.playground.core.service.dto.SideScoreEntry;
import org.springframework.core.convert.converter.Converter;

public class SaveGameScoreInputGraphQLDtoToSaveGameScoreRequest
        implements Converter<SaveGameScoreInputGraphQLDto, SaveGameScoreRequest> {
    @Override
    public SaveGameScoreRequest convert(SaveGameScoreInputGraphQLDto source) {
        SideScoreInputGraphQLDtoToSideScoreRequest score = new SideScoreInputGraphQLDtoToSideScoreRequest();
        return new SaveGameScoreRequest(
                source.gameId(),
                source.sides().stream()
                        .map(side -> new SideScoreEntry(side.participantId(), score.convert(side.score())))
                        .toList());
    }
}
