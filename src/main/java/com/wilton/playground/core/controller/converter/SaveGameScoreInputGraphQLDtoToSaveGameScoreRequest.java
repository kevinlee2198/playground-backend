package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.SaveGameScoreInputGraphQLDto;
import com.wilton.playground.core.controller.dto.SideScoreInputGraphQLDto;
import com.wilton.playground.core.domain.score.SetPoints;
import com.wilton.playground.core.domain.score.TennisSet;
import com.wilton.playground.core.service.dto.SaveGameScoreRequest;
import com.wilton.playground.core.service.dto.SideScoreEntry;
import com.wilton.playground.core.service.dto.SideScoreRequest;
import org.springframework.core.convert.converter.Converter;

public class SaveGameScoreInputGraphQLDtoToSaveGameScoreRequest
        implements Converter<SaveGameScoreInputGraphQLDto, SaveGameScoreRequest> {
    @Override
    public SaveGameScoreRequest convert(SaveGameScoreInputGraphQLDto source) {
        return new SaveGameScoreRequest(
                source.gameId(),
                source.sides().stream()
                        .map(side -> new SideScoreEntry(side.participantId(), score(side.score())))
                        .toList());
    }

    private static SideScoreRequest score(SideScoreInputGraphQLDto score) {
        if (score.points() != null) {
            return new SideScoreRequest.Points(score.points());
        }
        if (score.sets() != null) {
            return new SideScoreRequest.Sets(score.sets().stream()
                    .map(set -> new SetPoints(set.points()))
                    .toList());
        }
        return new SideScoreRequest.Tennis(score.tennisSets().stream()
                .map(set -> new TennisSet(set.games(), set.tiebreakPoints()))
                .toList());
    }
}
