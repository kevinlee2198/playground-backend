package com.wilton.playground.api.game.converter;

import com.wilton.playground.api.game.controller.dto.GameDto;
import com.wilton.playground.game.service.dto.GameSaveRequest;
import org.apache.commons.collections4.SetUtils;
import org.springframework.core.convert.converter.Converter;

public class GameDtoRequestSaveToGameSaveRequest implements Converter<GameDto.Request.Save, GameSaveRequest> {
    @Override
    public GameSaveRequest convert(GameDto.Request.Save source) {
        final GameSaveRequest destination = new GameSaveRequest();
        destination.setSportType(source.sportType());
        destination.setStartDate(source.startDate());
        destination.setEndDate(source.endDate());

        TeamInstanceDtoRequestSaveToTeamInstanceSaveRequest converter = new TeamInstanceDtoRequestSaveToTeamInstanceSaveRequest();
        SetUtils.emptyIfNull(source.teamInstances())
                .forEach(teamInstanceDtp -> destination.addTeamInstanceSaveRequest(converter.convert(teamInstanceDtp)));
        return destination;
    }
}
