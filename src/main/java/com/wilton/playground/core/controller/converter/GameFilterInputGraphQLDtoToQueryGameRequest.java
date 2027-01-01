package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.GameFilterInputGraphQLDto;
import com.wilton.playground.core.service.dto.QueryGameRequest;
import org.springframework.core.convert.converter.Converter;

public class GameFilterInputGraphQLDtoToQueryGameRequest
        implements Converter<GameFilterInputGraphQLDto, QueryGameRequest> {
    @Override
    public QueryGameRequest convert(GameFilterInputGraphQLDto source) {
        QueryGameRequest queryGameRequest = new QueryGameRequest();
        queryGameRequest.setGameStatuses(source.gameStatuses());
        queryGameRequest.setUserId(source.userId());
        queryGameRequest.setSportType(source.sportType());
        queryGameRequest.setStartAfter(source.startAfter());
        queryGameRequest.setStartBefore(source.startBefore());
        queryGameRequest.setActiveAfter(source.activeAfter());
        queryGameRequest.setOrganizedByMe(source.organizedByMe());
        queryGameRequest.setNotAnsweredByMe(source.notAnsweredByMe());
        queryGameRequest.setMyGames(source.myGames());
        queryGameRequest.setExpectsMe(source.expectsMe());
        queryGameRequest.setResultWaitsForMe(source.resultWaitsForMe());
        queryGameRequest.setVenueId(source.venueId());
        if (source.nearLocation() != null) {
            queryGameRequest.setNearLocation(new QueryGameRequest.NearLocation(
                    source.nearLocation().latitude(),
                    source.nearLocation().longitude(),
                    source.nearLocation().radiusMeters()));
        }
        return queryGameRequest;
    }
}
