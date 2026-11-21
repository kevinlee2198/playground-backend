package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.GameViewerCanGraphQLDto;
import com.wilton.playground.core.service.dto.GameCapabilities;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class GameCapabilitiesToGameViewerCanGraphQLDto implements Converter<GameCapabilities, GameViewerCanGraphQLDto> {
    @Override
    public @Nullable GameViewerCanGraphQLDto convert(GameCapabilities source) {
        GameViewerCanGraphQLDto destination = new GameViewerCanGraphQLDto();
        destination.setGameId(source.gameId());
        destination.setLeagueId(source.leagueId());
        destination.setGroupId(source.groupId());
        destination.setGameStatus(source.gameStatus());
        destination.setReadable(source.readable());
        destination.setUpdate(source.update());
        destination.setDelete(source.delete());
        destination.setStart(source.start());
        destination.setEnd(source.end());
        destination.setCancel(source.cancel());
        destination.setFinalizeResults(source.finalizeResults());
        destination.setUnfinalizeResults(source.unfinalizeResults());
        destination.setManageEditors(source.manageEditors());
        destination.setInvite(source.invite());
        destination.setEnterStats(source.enterStats());
        destination.setEnterOwnStats(source.enterOwnStats());
        destination.setJoin(source.join());
        destination.setLeave(source.leave());
        destination.setAddParticipants(source.addParticipants());
        destination.setAddMedia(source.addMedia());
        destination.setModerateMedia(source.moderateMedia());
        return destination;
    }
}
