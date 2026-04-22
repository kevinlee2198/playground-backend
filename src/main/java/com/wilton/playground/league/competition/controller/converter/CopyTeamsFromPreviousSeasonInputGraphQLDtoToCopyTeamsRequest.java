package com.wilton.playground.league.competition.controller.converter;

import com.wilton.playground.league.competition.controller.dto.CopyTeamsFromPreviousSeasonInputGraphQLDto;
import com.wilton.playground.league.competition.service.dto.CopyTeamsRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class CopyTeamsFromPreviousSeasonInputGraphQLDtoToCopyTeamsRequest
        implements Converter<CopyTeamsFromPreviousSeasonInputGraphQLDto, CopyTeamsRequest> {

    @Override
    public @Nullable CopyTeamsRequest convert(CopyTeamsFromPreviousSeasonInputGraphQLDto source) {
        boolean carryCaptains = source.carryCaptains() == null || source.carryCaptains();
        boolean dryRun = source.dryRun() != null && source.dryRun();
        return new CopyTeamsRequest(
                source.sourceSeasonId(), source.targetSeasonId(), source.teamIds(), carryCaptains, dryRun);
    }
}
