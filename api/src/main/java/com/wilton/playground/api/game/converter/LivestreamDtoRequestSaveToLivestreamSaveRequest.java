package com.wilton.playground.api.game.converter;

import com.wilton.playground.api.game.controller.dto.LivestreamDto;
import com.wilton.playground.game.service.dto.LivestreamSaveRequest;
import org.springframework.core.convert.converter.Converter;

public class LivestreamDtoRequestSaveToLivestreamSaveRequest implements Converter<LivestreamDto.Request.Save, LivestreamSaveRequest> {
    @Override
    public LivestreamSaveRequest convert(LivestreamDto.Request.Save source) {
        LivestreamSaveRequest livestreamSaveRequest = new LivestreamSaveRequest();
        livestreamSaveRequest.setGameId(source.gameId());
        livestreamSaveRequest.setUrl(source.url());
        livestreamSaveRequest.setStartDate(source.startDate());
        return livestreamSaveRequest;
    }
}
