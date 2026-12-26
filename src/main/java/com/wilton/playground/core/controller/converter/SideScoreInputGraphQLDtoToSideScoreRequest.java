package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.SideScoreInputGraphQLDto;
import com.wilton.playground.core.domain.score.SetPoints;
import com.wilton.playground.core.domain.score.TennisSet;
import com.wilton.playground.core.service.dto.SideScoreRequest;
import org.springframework.core.convert.converter.Converter;

class SideScoreInputGraphQLDtoToSideScoreRequest implements Converter<SideScoreInputGraphQLDto, SideScoreRequest> {
    @Override
    public SideScoreRequest convert(SideScoreInputGraphQLDto source) {
        if (source.points() != null) {
            return new SideScoreRequest.Points(source.points());
        }
        if (source.sets() != null) {
            return new SideScoreRequest.Sets(source.sets().stream()
                    .map(set -> new SetPoints(set.points()))
                    .toList());
        }
        return new SideScoreRequest.Tennis(source.tennisSets().stream()
                .map(set -> new TennisSet(set.games(), set.tiebreakPoints()))
                .toList());
    }
}
