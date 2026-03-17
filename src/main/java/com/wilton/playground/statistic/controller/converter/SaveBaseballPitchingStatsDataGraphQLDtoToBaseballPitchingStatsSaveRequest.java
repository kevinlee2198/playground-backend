package com.wilton.playground.statistic.controller.converter;

import com.wilton.playground.statistic.controller.dto.SaveBaseballPitchingStatsDataGraphQLDto;
import com.wilton.playground.statistic.service.dto.BaseballPitchingStatsSaveRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;
import org.springframework.graphql.data.ArgumentValue;

public class SaveBaseballPitchingStatsDataGraphQLDtoToBaseballPitchingStatsSaveRequest
        implements Converter<SaveBaseballPitchingStatsDataGraphQLDto, BaseballPitchingStatsSaveRequest> {
    @Override
    public @Nullable BaseballPitchingStatsSaveRequest convert(SaveBaseballPitchingStatsDataGraphQLDto source) {
        ArgumentValue<Integer> inningsPitchedThirds = InningsPitchedConverter.toThirds(source.inningsPitched());
        return BaseballPitchingStatsSaveRequest.builder()
                .playerId(source.playerId())
                .inningsPitchedThirds(inningsPitchedThirds)
                .hitsAllowed(source.hitsAllowed())
                .runsAllowed(source.runsAllowed())
                .earnedRuns(source.earnedRuns())
                .walks(source.walks())
                .strikeouts(source.strikeouts())
                .homeRunsAllowed(source.homeRunsAllowed())
                .hitBatsmen(source.hitBatsmen())
                .wildPitches(source.wildPitches())
                .pitchCount(source.pitchCount())
                .win(source.win())
                .loss(source.loss())
                .creditedSave(source.creditedSave())
                .build();
    }
}
