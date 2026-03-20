package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.GameFilterInputGraphQLDto;
import com.wilton.playground.core.service.dto.QueryGameRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class GameFilterInputGraphQLDtoToQueryGameRequest
        implements Converter<GameFilterInputGraphQLDto, QueryGameRequest> {
    @Override
    public @Nullable QueryGameRequest convert(GameFilterInputGraphQLDto source) {
        QueryGameRequest queryGameRequest = new QueryGameRequest();
        queryGameRequest.setGameStatus(source.gameStatus());
        queryGameRequest.setPlayerId(source.playerId());
        queryGameRequest.setSportType(source.sportType());
        queryGameRequest.setStartAfter(source.startAfter());
        queryGameRequest.setStartBefore(source.startBefore());
        queryGameRequest.setOrganizedByMe(source.organizedByMe());
        queryGameRequest.setInvitedToMe(source.invitedToMe());
        queryGameRequest.setMyGames(source.myGames());
        if (source.nearLocation() != null) {
            queryGameRequest.setNearLocationLatitude(source.nearLocation().latitude());
            queryGameRequest.setNearLocationLongitude(source.nearLocation().longitude());
            queryGameRequest.setNearLocationRadiusMeters(source.nearLocation().radiusMeters());
        }
        return queryGameRequest;
    }
}
